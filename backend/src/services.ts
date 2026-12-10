import bcrypt from 'bcryptjs';
import { createHmac, randomInt } from 'crypto';
import {
  Actor,
  assertCanBidRequest,
  assertCanCommentOnRequest,
  assertCanViewJob,
  assertCanViewRequest,
} from './authz';
import { removeAvatar, saveAvatar, saveImage } from './avatar';
import { config } from './config';
import { removeMediaFile, saveUploadedFile, type SavedMedia, type UploadedFile } from './media';
import { one, query, tx } from './db';
import { notifyUser } from './notify';
import { sendSms } from './sms';
import { emitToRequest, emitToUser } from './socket';
import { AppError, consumeRateLimit, finiteNumber, newId, safeEqualHex, signToken } from './utils';
import {
  Bid,
  Inspection,
  Job,
  PublicProfile,
  RequestComment,
  RequestMedia,
  Role,
  SafeUser,
  ServiceRequest,
  Technician,
  TechnicianSummary,
  User,
} from './types';

const CATEGORIES = ['electrical', 'plumbing', 'appliance', 'other'];
const EDITABLE_REQUEST_STATUSES = ['open', 'bidding', 'inspection'];
const DELETABLE_REQUEST_STATUSES = [...EDITABLE_REQUEST_STATUSES, 'cancelled'];
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const MAX_MESSAGE_LENGTH = 50000;

function skillList(value: any): string[] {
  if (Array.isArray(value)) return value.map(String);
  if (typeof value !== 'string') return [];
  const inner = value.replace(/^\{/, '').replace(/\}$/, '');
  if (!inner) return [];
  return inner.split(',').map((item) => item.trim().replace(/^"/, '').replace(/"$/, ''));
}

function cleanText(value: any, max: number): string {
  return String(value ?? '').trim().slice(0, max);
}

function safeUser(user: User): SafeUser {
  const { password_hash, ...rest } = user;
  return { ...rest, has_password: !!password_hash };
}

function otpHash(phone: string, code: string) {
  return createHmac('sha256', config.otpSecret).update(`${phone}:${code}`).digest('hex');
}

function otpRole(value: any): Role {
  return value === 'technician' ? 'technician' : 'homeowner';
}

export async function requestOtp(input: any) {
  const phone = cleanText(input?.phone, 40);
  const name = cleanText(input?.name, 120);
  const role = otpRole(input?.role);
  const address = cleanText(input?.address, 160);
  if (!phone) throw new AppError(400, 'Mobile number is required');
  const existing = await one<{ locked_until: string | null }>(
    'SELECT locked_until FROM otp_codes WHERE phone = $1',
    [phone]
  );
  if (existing?.locked_until && new Date(existing.locked_until).getTime() > Date.now()) {
    throw new AppError(429, 'Too many wrong codes. Try again later.');
  }
  if (!(await consumeRateLimit('otp:' + phone, 5, 10 * 60_000))) {
    throw new AppError(429, 'Too many verification requests. Try again later.');
  }
  const code = String(randomInt(100000, 1000000));
  await query(
    `INSERT INTO otp_codes(phone, code, expires_at, attempts, name, address, role, locked_until)
     VALUES($1,$2,now() + interval '5 minutes',0,$3,$4,$5,NULL)
     ON CONFLICT (phone) DO UPDATE SET
       code = EXCLUDED.code,
       expires_at = EXCLUDED.expires_at,
       name = EXCLUDED.name,
       address = EXCLUDED.address,
       role = EXCLUDED.role,
       locked_until = NULL`,
    [phone, otpHash(phone, code), name, address, role]
  );
  const sent = await sendSms(phone, `Your TechMatch verification code is ${code}.`);
  const showCode = config.exposeDevOtp || config.smsProvider === 'log' || !sent;
  return { phone, code: showCode ? code : undefined, smsDelivered: sent };
}

export async function verifyOtp(phoneInput: string, codeInput: string) {
  const phone = cleanText(phoneInput, 40);
  const code = cleanText(codeInput, 20);
  const otp = await one<{
    code: string;
    expires_at: string;
    attempts: number;
    locked_until: string | null;
    name: string;
    address: string;
    role: Role;
  }>('SELECT * FROM otp_codes WHERE phone = $1', [phone]);
  const locked = otp?.locked_until && new Date(otp.locked_until).getTime() > Date.now();
  if (!otp || locked || new Date(otp.expires_at).getTime() < Date.now()) {
    throw new AppError(400, 'Code expired. Please request a new one.');
  }
  if (!safeEqualHex(otp.code, otpHash(phone, code))) {
    const attempts = Number(otp.attempts || 0) + 1;
    const lockSql = attempts >= 5 ? `, locked_until = now() + interval '15 minutes'` : '';
    await query(`UPDATE otp_codes SET attempts = $2${lockSql} WHERE phone = $1`, [phone, attempts]);
    throw new AppError(400, 'Wrong code');
  }
  await query('DELETE FROM otp_codes WHERE phone = $1', [phone]);
  return findOrCreateUser(phone, otp.name, otp.role, otp.address);
}

async function findOrCreateUser(phone: string, name?: string, role?: string, address?: string) {
  let user = await one<User>('SELECT * FROM users WHERE phone = $1', [phone]);
  if (!user) {
    if (!name) throw new AppError(400, 'Name is required for a new account');
    const chosenRole: Role = role === 'technician' ? 'technician' : 'homeowner';
    user = await one<User>(
      'INSERT INTO users(id, phone, name, role, address) VALUES($1,$2,$3,$4,$5) RETURNING *',
      [newId(), phone, name, chosenRole, cleanText(address, 160)]
    );
    if (chosenRole === 'technician') {
      await query('INSERT INTO technicians(user_id, skills) VALUES($1,$2) ON CONFLICT DO NOTHING', [user!.id, []]);
    }
  }
  return { token: signToken(user!), user: safeUser(user!) };
}

export async function register(input: any) {
  const phone = cleanText(input?.phone, 40);
  const name = cleanText(input?.name, 120);
  const password = String(input?.password ?? '');
  const role = cleanText(input?.role, 20);
  const address = cleanText(input?.address, 160);

  if (!phone) throw new AppError(400, 'Mobile number is required');
  if (!name) throw new AppError(400, 'Name is required');
  if (role !== 'homeowner' && role !== 'technician') throw new AppError(400, 'Invalid account type');
  if (password.length < 8) throw new AppError(400, 'Password must be at least 8 characters');
  if (password.length > 128) throw new AppError(400, 'Password is too long');

  const existing = await one('SELECT id FROM users WHERE phone = $1', [phone]);
  if (existing) throw new AppError(409, 'An account with this mobile number already exists');
  const passwordHash = await bcrypt.hash(password, 10);

  try {
    const user = await tx(async (db) => {
      const rows = await db.query(
        'INSERT INTO users(id, phone, name, role, password_hash, address) VALUES($1,$2,$3,$4,$5,$6) RETURNING *',
        [newId(), phone, name, role, passwordHash, address]
      );
      const created = rows.rows[0] as User;
      if (role === 'technician') {
        await db.query('INSERT INTO technicians(user_id, skills) VALUES($1,$2) ON CONFLICT DO NOTHING', [created.id, []]);
      }
      return created;
    });
    return { token: signToken(user), user: safeUser(user) };
  } catch (err: any) {
    const message = String(err?.message || err);
    if (err?.code === '23505' || /duplicate key|unique constraint/i.test(message)) {
      throw new AppError(409, 'An account with this mobile number already exists');
    }
    throw err;
  }
}

export async function loginWithPassword(phone: string, password: string) {
  const user = await one<User>('SELECT * FROM users WHERE phone = $1', [phone]);
  if (!user || !user.password_hash || !(await bcrypt.compare(password, user.password_hash))) {
    throw new AppError(401, 'Invalid mobile number or password');
  }
  return { token: signToken(user), user: safeUser(user) };
}

export async function changePassword(userId: string, input: any) {
  const user = await one<User>('SELECT * FROM users WHERE id = $1', [userId]);
  if (!user) throw new AppError(404, 'User not found');

  const next = String(input.new_password ?? input.password ?? '');
  if (next.length < 8) throw new AppError(400, 'Password must be at least 8 characters');
  if (next.length > 128) throw new AppError(400, 'Password is too long');

  if (user.password_hash) {
    if (!(await bcrypt.compare(String(input.current_password || ''), user.password_hash))) {
      throw new AppError(400, 'Current password is incorrect');
    }
  }

  const nextHash = await bcrypt.hash(next, 10);
  await query('UPDATE users SET password_hash = $1 WHERE id = $2', [nextHash, userId]);
  return { ok: true, has_password: true };
}

export async function requestPasswordReset(input: any) {
  const phone = cleanText(input?.phone, 40);
  if (!phone) throw new AppError(400, 'Mobile number is required');
  const user = await one('SELECT id FROM users WHERE phone = $1', [phone]);
  if (!user) return { phone, ok: true };

  const locked = await one<{ locked_until: string | null }>(
    'SELECT locked_until FROM password_reset_codes WHERE phone = $1',
    [phone]
  );
  if (locked?.locked_until && new Date(locked.locked_until).getTime() > Date.now()) {
    throw new AppError(429, 'Too many wrong codes. Try again later.');
  }
  if (!(await consumeRateLimit('password-reset:' + phone, 5, 10 * 60_000))) {
    throw new AppError(429, 'Too many reset requests. Try again later.');
  }

  const code = String(randomInt(100000, 1000000));
  await query(
    `INSERT INTO password_reset_codes(phone, code, expires_at, attempts, locked_until)
     VALUES($1,$2,now() + interval '5 minutes',0,NULL)
     ON CONFLICT (phone) DO UPDATE SET
       code = EXCLUDED.code,
       expires_at = EXCLUDED.expires_at,
       attempts = 0,
       locked_until = NULL`,
    [phone, passwordResetHash(phone, code)]
  );
  const sent = await sendSms(phone, `Your TechMatch password reset code is ${code}.`);
  return { phone, ok: true, code: (config.exposeDevOtp || config.smsProvider === 'log' || !sent) ? code : undefined, smsDelivered: sent };
}

async function assertResetCode(phone: string, code: string) {
  const row = await one<{
    code: string;
    expires_at: string;
    attempts: number;
    locked_until: string | null;
  }>('SELECT * FROM password_reset_codes WHERE phone = $1', [phone]);
  const locked = row?.locked_until && new Date(row.locked_until).getTime() > Date.now();
  if (!row || locked || new Date(row.expires_at).getTime() < Date.now()) {
    throw new AppError(400, 'Code expired. Please request a new one.');
  }
  if (!safeEqualHex(row.code, passwordResetHash(phone, code))) {
    const attempts = Number(row.attempts || 0) + 1;
    const lockSql = attempts >= 5 ? `, locked_until = now() + interval '15 minutes'` : '';
    await query(`UPDATE password_reset_codes SET attempts = $2${lockSql} WHERE phone = $1`, [phone, attempts]);
    throw new AppError(400, 'Wrong code');
  }
}

export async function loginWithResetCode(phoneInput: string, codeInput: string) {
  const phone = cleanText(phoneInput, 40);
  const code = cleanText(codeInput, 20);
  if (!phone || !code) throw new AppError(400, 'Mobile number and verification code are required');
  await assertResetCode(phone, code);
  const user = await one<User>('SELECT * FROM users WHERE phone = $1', [phone]);
  if (!user) throw new AppError(404, 'Account not found');
  await query('DELETE FROM password_reset_codes WHERE phone = $1', [phone]);
  return { token: signToken(user), user: safeUser(user), ok: true };
}

export async function resetPasswordWithCode(input: any) {
  const phone = cleanText(input?.phone, 40);
  const code = cleanText(input?.code, 20);
  const next = String(input?.new_password ?? '');
  if (!phone || !code) throw new AppError(400, 'Mobile number and verification code are required');
  if (next.length < 8) throw new AppError(400, 'Password must be at least 8 characters');
  if (next.length > 128) throw new AppError(400, 'Password is too long');

  await assertResetCode(phone, code);
  const user = await one<User>('SELECT * FROM users WHERE phone = $1', [phone]);
  if (!user) throw new AppError(404, 'Account not found');
  const passwordHash = await bcrypt.hash(next, 10);
  await query('UPDATE users SET password_hash = $1 WHERE id = $2', [passwordHash, user.id]);
  await query('DELETE FROM password_reset_codes WHERE phone = $1', [phone]);
  const updated = { ...user, password_hash: passwordHash };
  return { token: signToken(updated), user: safeUser(updated), ok: true };
}

function passwordResetHash(phone: string, code: string) {
  return createHmac('sha256', config.otpSecret).update(`password-reset:${phone}:${code}`).digest('hex');
}

export async function me(userId: string) {
  const user = await one<User>('SELECT * FROM users WHERE id = $1', [userId]);
  if (!user) throw new AppError(404, 'User not found');
  const technician =
    user.role === 'technician'
      ? await one<Technician>('SELECT * FROM technicians WHERE user_id = $1', [userId])
      : null;
  return { ...safeUser(user), technician: technician ? { ...technician, skills: skillList(technician.skills) } : null };
}

export async function updateMyProfile(userId: string, input: any) {
  const current = await one<User>('SELECT * FROM users WHERE id = $1', [userId]);
  if (!current) throw new AppError(404, 'User not found');

  const phone = input.phone === undefined ? current.phone : cleanText(input.phone, 40);
  if (!phone) throw new AppError(400, 'Contact number cannot be empty');
  if (phone !== current.phone) {
    const duplicate = await one('SELECT id FROM users WHERE phone = $1 AND id <> $2', [phone, userId]);
    if (duplicate) throw new AppError(409, 'An account with this contact number already exists');
  }

  const name = input.name === undefined ? current.name : cleanText(input.name, 80);
  if (!name) throw new AppError(400, 'Name cannot be empty');
  const bio = input.bio === undefined ? current.bio : cleanText(input.bio, 1000);
  const address = input.address === undefined ? current.address : cleanText(input.address, 160);
  const smsEnabled =
    input.sms_enabled === undefined ? current.sms_enabled : !!input.sms_enabled;
  const smsNumber =
    input.sms_number === undefined ? current.sms_number : cleanText(input.sms_number, 32);
  const smsGateway =
    input.sms_gateway === undefined ? current.sms_gateway : cleanText(input.sms_gateway, 32);

  let avatarUrl = current.avatar_url;
  let uploaded = '';
  if (typeof input.avatar_data_url === 'string' && input.avatar_data_url) {
    uploaded = await saveAvatar(userId, input.avatar_data_url);
    avatarUrl = uploaded;
  } else if (input.avatar_url === '') {
    avatarUrl = '';
  }

  try {
    await one<User>(
      `UPDATE users SET name = $1, bio = $2, address = $3, avatar_url = $4, sms_enabled = $5,
         sms_number = $6, sms_gateway = $7, phone = $8 WHERE id = $9 RETURNING *`,
      [name, bio, address, avatarUrl, smsEnabled, smsNumber, smsGateway, phone, userId]
    );
  } catch (error) {
    await removeAvatar(uploaded).catch(() => {});
    throw error;
  }

  if (avatarUrl !== current.avatar_url) await removeAvatar(current.avatar_url).catch(() => {});

  if (
    current.role === 'technician' &&
    (input.skills !== undefined ||
      input.address !== undefined ||
      input.is_available !== undefined ||
      input.bio !== undefined)
  ) {
    const tech = await one<Technician>('SELECT * FROM technicians WHERE user_id = $1', [userId]);
    if (tech) {
      await query(
        `UPDATE technicians SET skills = $1, bio = $2, address = $3, is_available = $4
         WHERE user_id = $5`,
        [
          input.skills !== undefined ? skillList(input.skills) : tech.skills,
          bio,
          address,
          input.is_available === undefined ? tech.is_available : !!input.is_available,
          userId,
        ]
      );
    }
  }

  return me(userId);
}

export async function getProfile(userId: string) {
  const profile = await one<Technician & { user_address: string }>(
    `SELECT t.*, u.name, u.phone, u.avatar_url, u.address AS user_address FROM technicians t
     JOIN users u ON u.id = t.user_id WHERE t.user_id = $1`,
    [userId]
  );
  if (!profile) return null;
  return { ...profile, skills: skillList(profile.skills), address: profile.address || profile.user_address };
}

export async function getTechnicianProfile(userId: string) {
  const technician = await getProfile(userId);
  if (!technician) throw new AppError(404, 'Technician not found');
  const reviews = await listReviews(userId);
  return { ...technician, reviews };
}

export async function getPublicProfile(userId: string): Promise<PublicProfile> {
  const user = await one<PublicProfile>(
    `SELECT id, name, role, bio, address, avatar_url, created_at FROM users WHERE id = $1`,
    [userId]
  );
  if (!user) throw new AppError(404, 'User not found');
  if (user.role !== 'technician') return { ...user, technician: null };
  const technician = await getTechnicianProfile(userId);
  const { phone, user_address, ...publicTechnician } = technician as any;
  return { ...user, technician: publicTechnician };
}

export async function listTechnicians(skill?: string, search?: string) {
  const rows = await query<any>(
    `SELECT t.*, u.name, u.phone, u.avatar_url, u.address AS user_address FROM technicians t
     JOIN users u ON u.id = t.user_id
     WHERE t.is_available = true
     ORDER BY t.verification_status DESC, t.rating DESC`
  );
  const term = (search || '').toLowerCase();
  return rows.filter((row) => {
    const skills = skillList(row.skills);
    const matchesSkill = !skill || skills.includes(skill) || skills.includes('other');
    const matchesSearch =
      !term ||
      String(row.name || '').toLowerCase().includes(term) ||
      String(row.bio || '').toLowerCase().includes(term) ||
      String(row.address || row.user_address || '').toLowerCase().includes(term);
    return matchesSkill && matchesSearch;
  }).map((row) => ({ ...row, skills: skillList(row.skills), address: row.address || row.user_address }));
}

export async function upsertProfile(userId: string, input: any) {
  const skills: string[] = Array.isArray(input.skills)
    ? input.skills.filter((s: any) => typeof s === 'string')
    : [];
  await one(
    `INSERT INTO technicians(user_id, skills, bio, address, lat, lng, credentials, is_available)
     VALUES($1,$2,$3,$4,$5,$6,$7,$8)
     ON CONFLICT (user_id) DO UPDATE SET
       skills = EXCLUDED.skills, bio = EXCLUDED.bio, address = EXCLUDED.address,
       lat = EXCLUDED.lat, lng = EXCLUDED.lng, credentials = EXCLUDED.credentials,
       is_available = EXCLUDED.is_available`,
    [
      userId,
      skills,
      input.bio || '',
      input.address || '',
      input.lat ?? null,
      input.lng ?? null,
      JSON.stringify(input.credentials || []),
      input.is_available !== false,
    ]
  );
  if (input.address !== undefined) {
    await query('UPDATE users SET address = $1 WHERE id = $2', [input.address || '', userId]);
  }
  return getProfile(userId);
}

export async function setAvailability(userId: string, available: boolean) {
  return one(
    'UPDATE technicians SET is_available = $2 WHERE user_id = $1 RETURNING *',
    [userId, available]
  );
}


function validateCategory(category: string) {
  if (!CATEGORIES.includes(category)) throw new AppError(400, 'Invalid category');
}

async function requireOwnedRequest(id: string, userId: string, role: Role, allowedStatuses: string[]) {
  if (!UUID_PATTERN.test(String(id || ''))) throw new AppError(400, 'Invalid request id');
  const row = await getRequest(id);
  if (row.homeowner_id !== userId && role !== 'admin') throw new AppError(403, 'Not your request');
  if (!allowedStatuses.includes(row.status)) throw new AppError(409, 'This request can no longer be changed');
  return row;
}

type SavedRequestMedia = {
  photos: SavedMedia[];
  video: SavedMedia | null;
};

function imageDataUrlMime(value: string): string {
  const match = /^data:(image\/(?:jpeg|png|webp|gif));base64,/i.exec(value);
  return match ? match[1].toLowerCase() : 'image/jpeg';
}

function decodeVideoDataUrl(value: string): { mime: string; bytes: Buffer } | null {
  const match = /^data:(video\/(?:mp4|webm|quicktime));base64,([A-Za-z0-9+/=\s]+)$/i.exec(value);
  if (!match) return null;
  return { mime: match[1].toLowerCase(), bytes: Buffer.from(match[2].replace(/\s/g, ''), 'base64') };
}

async function saveRequestMedia(id: string, input: any): Promise<SavedRequestMedia> {
  const files = Array.isArray(input.photoFiles) ? input.photoFiles : [];
  const dataUrls = Array.isArray(input.photo_data_urls)
    ? input.photo_data_urls.filter((item: any) => typeof item === 'string' && item)
    : typeof input.photo_data_url === 'string' && input.photo_data_url
      ? [input.photo_data_url]
      : [];
  const photoSources: Array<UploadedFile | string> = [...files, ...dataUrls];
  if (photoSources.length > 5) throw new AppError(400, 'You can attach up to 5 photos');

  const photos: SavedMedia[] = [];
  for (let index = 0; index < photoSources.length; index += 1) {
    const source = photoSources[index];
    if (typeof source === 'string') {
      photos.push({
        url: await saveImage(`request-${id}-${index}`, source, 12_000_000),
        mime: imageDataUrlMime(source),
        size: 0,
        durationSec: 0,
      });
    } else {
      photos.push(await saveUploadedFile(`request-${id}-${index}`, source, 'image', 12_000_000));
    }
  }

  let video: SavedMedia | null = null;
  if (input.videoFile) {
    video = await saveUploadedFile(`request-${id}-video`, input.videoFile as UploadedFile, 'video', 30_000_000);
  } else if (typeof input.video_data_url === 'string' && input.video_data_url) {
    const decoded = decodeVideoDataUrl(input.video_data_url);
    if (!decoded) throw new AppError(400, 'Use an MP4, WebM or MOV video');
    video = await saveUploadedFile(`request-${id}-video`, {
      buffer: decoded.bytes,
      mimetype: decoded.mime,
      size: decoded.bytes.length,
    }, 'video', 30_000_000);
  }
  return { photos, video };
}

async function persistRequestMedia(id: string, media: SavedRequestMedia) {
  await query('DELETE FROM service_request_media WHERE request_id = $1', [id]);
  let sortOrder = 0;
  for (const photo of media.photos) {
    await query(
      `INSERT INTO service_request_media
        (id, request_id, kind, url, mime, size_bytes, duration_sec, sort_order)
       VALUES($1,$2,'photo',$3,$4,$5,0,$6)`,
      [newId(), id, photo.url, photo.mime, photo.size, sortOrder++]
    );
  }
  if (media.video) {
    await query(
      `INSERT INTO service_request_media
        (id, request_id, kind, url, mime, size_bytes, duration_sec, sort_order)
       VALUES($1,$2,'video',$3,$4,$5,$6,$7)`,
      [newId(), id, media.video.url, media.video.mime, media.video.size, media.video.durationSec, sortOrder++]
    );
  }
}

async function removeSavedMedia(media: SavedRequestMedia) {
  for (const item of [...media.photos, ...(media.video ? [media.video] : [])]) {
    await removeMediaFile(item.url).catch(() => {});
  }
}

async function requestMediaRows(id: string): Promise<RequestMedia[]> {
  return query<RequestMedia>(
    `SELECT id, request_id, kind, url, mime, size_bytes, duration_sec, sort_order
     FROM service_request_media WHERE request_id = $1 ORDER BY sort_order ASC`,
    [id]
  );
}

async function withRequestMedia<T extends ServiceRequest>(row: T | null): Promise<T | null> {
  if (!row) return null;
  const rows = await requestMediaRows(row.id);
  const photos = rows.filter((item) => item.kind === 'photo').map((item) => item.url);
  const videos = rows.filter((item) => item.kind === 'video');
  if (!rows.length) {
    if (row.photo_url) photos.push(row.photo_url);
    if (row.video_url) {
      videos.push({
        id: '',
        request_id: row.id,
        kind: 'video',
        url: row.video_url,
        mime: row.video_mime || '',
        size_bytes: Number(row.video_size_bytes || 0),
        duration_sec: Number(row.video_duration_sec || 0),
        sort_order: 0,
      });
    }
  }
  return {
    ...row,
    photo_urls: photos,
    videos,
    photo_url: photos[0] || '',
    video_url: videos[0]?.url || '',
    video_mime: videos[0]?.mime || '',
    video_size_bytes: videos[0]?.size_bytes || 0,
    video_duration_sec: videos[0]?.duration_sec || 0,
  };
}

export async function createRequest(homeownerId: string, input: any) {
  validateCategory(input.category);
  if (input.budget_min !== undefined && input.budget_min !== null && input.budget_min !== '') {
    finiteNumber(input.budget_min, 'budget_min');
  }
  if (input.budget_max !== undefined && input.budget_max !== null && input.budget_max !== '') {
    finiteNumber(input.budget_max, 'budget_max');
  }

  const id = newId();
  const media = await saveRequestMedia(id, input);

  let created: ServiceRequest | null;
  try {
    created = await one<ServiceRequest>(
      `INSERT INTO service_requests
        (id, homeowner_id, category, title, description, address, lat, lng,
         budget_min, budget_max, needs_inspection, photo_url,
         video_url, video_mime, video_size_bytes, video_duration_sec)
       VALUES($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16) RETURNING *`,
      [
        id,
        homeownerId,
        input.category,
        input.title,
        input.description || '',
        input.address || '',
        input.lat ?? null,
        input.lng ?? null,
        input.budget_min || null,
        input.budget_max || null,
        !!input.needs_inspection,
        media.photos[0]?.url || '',
        media.video?.url || '',
        media.video?.mime || '',
        media.video?.size || 0,
        media.video?.durationSec || 0,
      ]
    );
    await persistRequestMedia(id, media);
  } catch (error) {
    await removeSavedMedia(media);
    throw error;
  }

  const techs = await query<{ user_id: string; skills: any }>(
    'SELECT user_id, skills FROM technicians WHERE is_available = true LIMIT 100'
  );
  for (const tech of techs) {
    const skills = skillList(tech.skills);
    if (!skills.includes(input.category) && !skills.includes('other')) continue;
    await notifyUser(
      tech.user_id,
      'New repair request nearby',
      `${created!.title} (${created!.category})`,
      {
        type: 'request',
        requestId: created!.id,
        smsText: `TechMatch: New ${created!.category} request - ${created!.title}. Open app to bid.`,
      }
    );
  }
  return (await withRequestMedia(created))!;
}

export async function getRequest(id: string) {
  const row = await one<ServiceRequest>(
    `SELECT sr.*, u.name AS homeowner_name, u.avatar_url AS homeowner_avatar_url
     FROM service_requests sr JOIN users u ON u.id = sr.homeowner_id
     WHERE sr.id = $1`,
    [id]
  );
  if (!row) throw new AppError(404, 'Request not found');
  return (await withRequestMedia(row))!;
}

export async function getRequestForUser(id: string, actor: Actor) {
  await assertCanViewRequest(actor, id);
  return getRequest(id);
}

export async function updateRequest(id: string, userId: string, role: Role, input: any) {
  const row = await requireOwnedRequest(id, userId, role, EDITABLE_REQUEST_STATUSES);
  const category = input.category === undefined ? row.category : input.category;
  validateCategory(category);
  const title = input.title === undefined ? row.title : String(input.title || '').trim();
  if (!title) throw new AppError(400, 'Missing required field: title');
  if (title.length > 120) throw new AppError(400, 'Title must be 120 characters or fewer');
  const description = input.description === undefined
    ? String(row.description || '')
    : String(input.description || '').trim();
  if (description.length > 5000) throw new AppError(400, 'Details must be 5000 characters or fewer');
  const address = input.address === undefined ? String(row.address || '') : String(input.address || '').trim();
  const budgetValue = (value: any, fallback: any, label: string) =>
    value === undefined ? fallback : (value === null || value === '' ? null : finiteNumber(value, label));
  const budgetMin = budgetValue(input.budget_min, row.budget_min, 'budget_min');
  const budgetMax = budgetValue(input.budget_max, row.budget_max, 'budget_max');
  const needsInspection = input.needs_inspection === undefined ? row.needs_inspection : !!input.needs_inspection;

  const oldMedia = await requestMediaRows(row.id);
  const hasNewMedia =
    (Array.isArray(input.photoFiles) && input.photoFiles.length > 0) ||
    (Array.isArray(input.photo_data_urls) && input.photo_data_urls.length > 0) ||
    (typeof input.photo_data_url === 'string' && !!input.photo_data_url) ||
    !!input.videoFile ||
    (typeof input.video_data_url === 'string' && !!input.video_data_url);
  const nextMedia = hasNewMedia || input.remove_photo ? await saveRequestMedia(row.id, input) : null;
  const nextPhoto = nextMedia
    ? nextMedia.photos[0]?.url || ''
    : row.photo_url || '';
  const nextVideo = nextMedia
    ? nextMedia.video
    : row.video_url
      ? {
          url: row.video_url,
          mime: row.video_mime || '',
          size: Number(row.video_size_bytes || 0),
          durationSec: Number(row.video_duration_sec || 0),
        }
      : null;

  let updated: ServiceRequest | null;
  try {
    updated = await one<ServiceRequest>(
      `UPDATE service_requests
       SET category=$1, title=$2, description=$3, address=$4,
           budget_min=$5, budget_max=$6, needs_inspection=$7,
           photo_url=$8, video_url=$9, video_mime=$10,
           video_size_bytes=$11, video_duration_sec=$12, updated_at=now()
       WHERE id=$13 RETURNING *`,
      [
        category,
        title,
        description,
        address,
        budgetMin,
        budgetMax,
        needsInspection,
        nextPhoto,
        nextVideo?.url || '',
        nextVideo?.mime || '',
        nextVideo?.size || 0,
        nextVideo?.durationSec || 0,
        row.id,
      ]
    );
    if (nextMedia) await persistRequestMedia(row.id, nextMedia);
  } catch (error) {
    if (nextMedia) await removeSavedMedia(nextMedia);
    throw error;
  }
  if (!updated) throw new AppError(404, 'Request not found');
  if (nextMedia) {
    for (const old of oldMedia) await removeMediaFile(old.url).catch(() => {});
  }
  const result = (await withRequestMedia(updated))!;
  emitToRequest(row.id, 'request:updated', result);
  return result;
}

export async function deleteRequest(id: string, userId: string, role: Role) {
  const row = await requireOwnedRequest(id, userId, role, DELETABLE_REQUEST_STATUSES);
  const job = await one('SELECT 1 FROM jobs WHERE request_id = $1', [row.id]);
  if (job) throw new AppError(409, 'This request has a job and cannot be deleted');
  const oldMedia = await requestMediaRows(row.id);

  await tx(async (db) => {
    await db.query('DELETE FROM inspections WHERE request_id = $1', [row.id]);
    await db.query('DELETE FROM bids WHERE request_id = $1', [row.id]);
    await db.query('DELETE FROM request_comments WHERE request_id = $1', [row.id]);
    await db.query('DELETE FROM messages WHERE request_id = $1', [row.id]);
    await db.query('DELETE FROM service_request_media WHERE request_id = $1', [row.id]);
    const deleted = await db.query('DELETE FROM service_requests WHERE id = $1 RETURNING id', [row.id]);
    if (!deleted.rows.length) throw new AppError(404, 'Request not found');
  });
  for (const item of oldMedia) await removeMediaFile(item.url).catch(() => {});
  await removeAvatar(row.photo_url).catch(() => {});
  await removeMediaFile(row.video_url).catch(() => {});
  emitToRequest(row.id, 'request:deleted', { id: row.id });
  return { id: row.id };
}

export async function listRequestComments(requestId: string, actor?: Actor) {
  if (actor) await assertCanViewRequest(actor, requestId);
  else await getRequest(requestId);
  return query<RequestComment>(
    `SELECT c.*, u.name, u.avatar_url, CASE WHEN t.address = '' THEN u.address ELSE t.address END AS address,
            t.rating, t.completed_jobs, t.verification_status, t.is_available, t.skills, t.bio
     FROM request_comments c
     JOIN users u ON u.id = c.technician_id
     JOIN technicians t ON t.user_id = c.technician_id
     WHERE c.request_id = $1 ORDER BY c.created_at ASC`,
    [requestId]
  );
}

export async function addRequestComment(requestId: string, technicianId: string, input: any) {
  const body = String(input.body || '').trim();
  if (!body) throw new AppError(400, 'Comment cannot be empty');
  if (body.length > 1000) throw new AppError(400, 'Comment is too long');
  await assertCanCommentOnRequest({ id: technicianId, role: 'technician' }, requestId);
  const request = await getRequest(requestId);
  const inserted = await one<{ id: string }>(
    `INSERT INTO request_comments(id, request_id, technician_id, body)
     VALUES($1,$2,$3,$4) RETURNING id`,
    [newId(), requestId, technicianId, body]
  );
  try {
    await notifyUser(
      request.homeowner_id,
      'Technician commented on your request',
      `${body.slice(0, 120)}`,
      {
        type: 'comment',
        requestId,
        smsText: `TechMatch: A technician commented on your request: ${body.slice(0, 100)}`,
      }
    );
  } catch (error) {
    console.error('[comment] notification failed:', error);
  }
  const comments = await listRequestComments(requestId);
  return comments.find((comment) => comment.id === inserted!.id) || inserted;
}

export async function listRequests(filters: {
  userId: string;
  role: Role;
  status?: string;
  category?: string;
  scope?: string;
}) {
  const params: any[] = [];
  const where: string[] = [];

  if (filters.role === 'admin') {
    where.push('true');
  } else if (filters.role === 'homeowner') {
    params.push(filters.userId);
    where.push(`sr.homeowner_id = $${params.length}`);
  } else {
    where.push(`sr.status IN ('open','inspection','bidding')`);
    params.push(filters.userId);
    where.push(
      `sr.id NOT IN (SELECT request_id FROM bids WHERE technician_id = $${params.length})`
    );
  }
  if (filters.status) {
    params.push(filters.status);
    where.push(`sr.status = $${params.length}`);
  }
  if (filters.category) {
    params.push(filters.category);
    where.push(`sr.category = $${params.length}`);
  }

  const rows = await query<ServiceRequest>(
    `SELECT sr.*, h.name AS homeowner_name, h.avatar_url AS homeowner_avatar_url,
            COALESCE(cc.comment_count, 0) AS comment_count
     FROM service_requests sr
     JOIN users h ON h.id = sr.homeowner_id
     LEFT JOIN (SELECT request_id, COUNT(*) AS comment_count FROM request_comments GROUP BY request_id) cc
       ON cc.request_id = sr.id
     WHERE ${where.join(' AND ')} ORDER BY sr.created_at DESC`,
    params
  );
  return Promise.all(rows.map((row) => withRequestMedia(row)));
}

export async function updateRequestStatus(id: string, status: string, userId: string, role: Role) {
  const allowed = ['open', 'inspection', 'bidding', 'assigned', 'in_progress', 'completed', 'cancelled'];
  if (!allowed.includes(status)) throw new AppError(400, 'Invalid status');
  const updated = await tx(async (db) => {
    const rowRes = await db.query('SELECT homeowner_id FROM service_requests WHERE id = $1', [id]);
    const row = rowRes.rows[0];
    if (!row) throw new AppError(404, 'Request not found');
    if (role !== 'admin' && row.homeowner_id !== userId) throw new AppError(403, 'Not your request');
    const updatedRes = await db.query(
      'UPDATE service_requests SET status = $2 WHERE id = $1 RETURNING *',
      [id, status]
    );
    return updatedRes.rows[0] as ServiceRequest;
  });
  const result = (await withRequestMedia(updated))!;
  emitToRequest(id, 'request:updated', result);
  return result;
}


export async function enrichBid(bid: Bid) {
  const tech = await one<TechnicianSummary>(
    `SELECT u.id AS user_id, u.name, u.avatar_url, CASE WHEN t.address = '' THEN u.address ELSE t.address END AS address,
            t.rating, t.verification_status, t.completed_jobs, t.is_available, t.skills, t.bio
     FROM users u JOIN technicians t ON t.user_id = u.id WHERE u.id = $1`,
    [bid.technician_id]
  );
  return { ...bid, technician: tech };
}

export async function listBids(
  filters: { requestId?: string; technicianId?: string },
  actor?: Actor
) {
  const params: any[] = [];
  const where: string[] = [];
  if (filters.requestId) {
    params.push(filters.requestId);
    where.push(`b.request_id = $${params.length}`);
  }
  if (filters.technicianId) {
    params.push(filters.technicianId);
    where.push(`b.technician_id = $${params.length}`);
  }
  if (actor && actor.role !== 'admin') {
    params.push(actor.id);
    where.push(`(sr.homeowner_id = $${params.length} OR b.technician_id = $${params.length})`);
  }
  const from = actor
    ? 'FROM bids b JOIN service_requests sr ON sr.id = b.request_id'
    : 'FROM bids b';
  const rows = await query<Bid>(
    `SELECT b.* ${from} WHERE ${where.length ? where.join(' AND ') : 'true'} ORDER BY b.created_at DESC`,
    params
  );
  return Promise.all(rows.map(enrichBid));
}

export async function placeBid(technicianId: string, input: any) {
  await assertCanBidRequest({ id: technicianId, role: 'technician' }, input.request_id);
  const amount = finiteNumber(input.amount, 'amount');
  const kind = input.kind === 'inspection' ? 'inspection' : 'quote';
  const note = String(input.note || '');

  const { request, bid } = await tx(async (db) => {
    const requestRes = await db.query('SELECT * FROM service_requests WHERE id = $1', [
      input.request_id,
    ]);
    const request = requestRes.rows[0] as ServiceRequest | undefined;
    if (!request) throw new AppError(404, 'Request not found');
    if (!['open', 'inspection', 'bidding'].includes(request.status)) {
      throw new AppError(409, 'This request is no longer accepting bids');
    }

    const bidRes = await db.query(
      `INSERT INTO bids(id, request_id, technician_id, amount, note, kind, valid_until)
       VALUES($1,$2,$3,$4,$5,$6,$7)
       ON CONFLICT (request_id, technician_id, kind) DO UPDATE SET
         amount = EXCLUDED.amount, note = EXCLUDED.note, status = 'pending',
         valid_until = EXCLUDED.valid_until, updated_at = now()
       RETURNING *`,
      [newId(), request.id, technicianId, amount, note, kind, input.valid_until || null]
    );
    const bid = bidRes.rows[0] as Bid;

    if (kind === 'inspection') {
      await db.query(
        `INSERT INTO inspections(id, request_id, bid_id, technician_id, scheduled_at, notes)
         VALUES($1,$2,$3,$4,$5,$6)`,
        [newId(), request.id, bid.id, technicianId, input.scheduled_at || null, note]
      );
    }

    await db.query(
      `UPDATE service_requests SET status = 'bidding' WHERE id = $1 AND status = 'open'`,
      [request.id]
    );
    return { request, bid };
  });

  const enriched = await enrichBid(bid);
  emitToRequest(request.id, 'bid:new', enriched);
  emitToUser(request.homeowner_id, 'bid:new', enriched);
  await notifyUser(
    request.homeowner_id,
    kind === 'inspection' ? 'Inspection offer received' : 'New bid received',
    `₱${amount.toFixed(2)} - ${note || 'TechMatch bid'}`,
    {
      type: 'bid',
      requestId: request.id,
      smsText: `TechMatch: ${kind === 'inspection' ? 'Inspection offer' : 'Bid'} ₱${amount.toFixed(2)} for "${request.title}". Reply ACCEPT ${bid.id}`,
    }
  );
  return enriched;
}

export async function getBid(id: string) {
  const bid = await one<Bid>('SELECT * FROM bids WHERE id = $1', [id]);
  if (!bid) throw new AppError(404, 'Bid not found');
  return bid;
}

export async function acceptBid(bidId: string, homeownerId: string) {
  const result = await tx(async (db) => {
    const bidRes = await db.query('SELECT * FROM bids WHERE id = $1', [bidId]);
    const bid: Bid | undefined = bidRes.rows[0];
    if (!bid) throw new AppError(404, 'Bid not found');
    if (bid.status !== 'pending') throw new AppError(409, 'Bid is no longer available');

    const reqRes = await db.query('SELECT * FROM service_requests WHERE id = $1', [
      bid.request_id,
    ]);
    const request: ServiceRequest = reqRes.rows[0];
    if (!request || request.homeowner_id !== homeownerId) {
      throw new AppError(403, 'Only the homeowner can accept this bid');
    }
    if (!['open', 'bidding', 'inspection'].includes(request.status)) {
      throw new AppError(409, 'This request cannot accept a bid now');
    }

    await db.query(`UPDATE bids SET status = 'accepted' WHERE id = $1`, [bidId]);
    await db.query(
      `UPDATE bids SET status = 'rejected'
       WHERE request_id = $1 AND id <> $2 AND status = 'pending'`,
      [bid.request_id, bidId]
    );

    if (bid.kind === 'inspection') {
      await db.query(
        `UPDATE inspections SET bid_id = $1, status = 'scheduled'
         WHERE request_id = $2 AND technician_id = $3 AND status = 'scheduled'`,
        [bidId, bid.request_id, bid.technician_id]
      );
      await db.query(`UPDATE service_requests SET status = 'inspection' WHERE id = $1`, [
        bid.request_id,
      ]);
      const techRes = await db.query('SELECT name FROM users WHERE id = $1', [bid.technician_id]);
      return {
        bid,
        request,
        job: null as Job | null,
        kind: 'inspection' as const,
        technicianName: techRes.rows[0]?.name as string | undefined,
      };
    }

    const jobRes = await db.query(
      `INSERT INTO jobs(id, request_id, bid_id, homeowner_id, technician_id, amount)
       VALUES($1,$2,$3,$4,$5,$6) RETURNING *`,
      [newId(), bid.request_id, bid.id, homeownerId, bid.technician_id, bid.amount]
    );
    await db.query(`UPDATE service_requests SET status = 'assigned' WHERE id = $1`, [
      bid.request_id,
    ]);
    const techRes = await db.query('SELECT name FROM users WHERE id = $1', [bid.technician_id]);
    return {
      bid,
      request,
      job: jobRes.rows[0] as Job,
      kind: 'quote' as const,
      technicianName: techRes.rows[0]?.name as string | undefined,
    };
  });

  if (result.kind === 'inspection') {
    await notifyUser(
      result.bid.technician_id,
      'Inspection approved',
      `Homeowner approved your inspection for "${result.request.title}".`,
      {
        type: 'inspection',
        requestId: result.request.id,
        smsText: `TechMatch: Inspection approved for "${result.request.title}".`,
      }
    );
  } else {
    await notifyUser(
      result.bid.technician_id,
      'You got the job!',
      `"${result.request.title}" assigned to you. Amount ₱${Number(result.bid.amount).toFixed(2)}.`,
      {
        type: 'job',
        requestId: result.request.id,
        smsText: `TechMatch: Job assigned "${result.request.title}" ₱${Number(result.bid.amount).toFixed(2)}.`,
      }
    );
    emitToUser(result.bid.technician_id, 'job:created', result.job);
  }

  emitToRequest(result.request.id, 'request:updated', {
    ...result.request,
    status: result.kind === 'inspection' ? 'inspection' : 'assigned',
  });
  emitToUser(homeownerId, 'bid:accepted', result.bid);

  return {
    job: result.job,
    request: { ...result.request, status: result.kind === 'inspection' ? 'inspection' : 'assigned' },
    technician: result.technicianName,
  };
}

export async function rejectBid(bidId: string, homeownerId: string) {
  const bid = await getBid(bidId);
  const request = await getRequest(bid.request_id);
  if (request.homeowner_id !== homeownerId) throw new AppError(403, 'Not your request');
  const updated = await one<Bid>(
    `UPDATE bids SET status = 'rejected' WHERE id = $1 AND status = 'pending' RETURNING *`,
    [bidId]
  );
  if (!updated) throw new AppError(409, 'Bid cannot be rejected');
  await notifyUser(bid.technician_id, 'Bid rejected', `Your bid for "${request.title}" was not selected.`, {
    type: 'bid',
    requestId: request.id,
    smsText: `TechMatch: Your bid for "${request.title}" was not selected.`,
  });
  return updated;
}

export async function withdrawBid(bidId: string, technicianId: string) {
  const updated = await one<Bid>(
    `UPDATE bids SET status = 'withdrawn' WHERE id = $1 AND technician_id = $2 AND status = 'pending' RETURNING *`,
    [bidId, technicianId]
  );
  if (!updated) throw new AppError(404, 'Pending bid not found');
  return updated;
}


export async function listInspections(
  requestId?: string,
  technicianId?: string,
  homeownerId?: string,
  actor?: Actor
) {
  const params: any[] = [];
  const where: string[] = [];
  if (requestId) {
    params.push(requestId);
    where.push(`i.request_id = $${params.length}`);
  }
  if (technicianId) {
    params.push(technicianId);
    where.push(`i.technician_id = $${params.length}`);
  }
  if (homeownerId) {
    params.push(homeownerId);
    where.push(
      `i.request_id IN (SELECT id FROM service_requests WHERE homeowner_id = $${params.length})`
    );
  }
  if (actor && actor.role !== 'admin') {
    params.push(actor.id);
    where.push(`(sr.homeowner_id = $${params.length} OR i.technician_id = $${params.length})`);
  }
  const from = actor
    ? 'FROM inspections i JOIN service_requests sr ON sr.id = i.request_id'
    : 'FROM inspections i';
  return query<Inspection>(
    `SELECT i.* ${from} WHERE ${where.length ? where.join(' AND ') : 'true'} ORDER BY i.created_at DESC`,
    params
  );
}

export async function completeInspection(
  inspectionId: string,
  technicianId: string,
  notes: string,
  finalAmount: any
) {
  const amount = finiteNumber(finalAmount, 'final_amount');
  const outcome = await tx(async (db) => {
    const inspectionRes = await db.query('SELECT * FROM inspections WHERE id = $1', [
      inspectionId,
    ]);
    const inspection = inspectionRes.rows[0] as Inspection | undefined;
    if (!inspection) throw new AppError(404, 'Inspection not found');
    if (inspection.technician_id !== technicianId) throw new AppError(403, 'Not your inspection');
    if (inspection.status !== 'scheduled') throw new AppError(409, 'Inspection already completed');

    await db.query(
      `UPDATE inspections SET status = 'done', notes = $2, final_amount = $3 WHERE id = $1`,
      [inspectionId, notes || inspection.notes, amount]
    );
    const bidRes = await db.query(
      `INSERT INTO bids(id, request_id, technician_id, amount, note, kind, status)
       VALUES($1,$2,$3,$4,$5,'quote','pending')
       ON CONFLICT (request_id, technician_id, kind) DO UPDATE SET
         amount = EXCLUDED.amount, note = EXCLUDED.note, status = 'pending', updated_at = now()
       RETURNING *`,
      [
        newId(),
        inspection.request_id,
        technicianId,
        amount,
        `Final quote after inspection. ${notes || ''}`,
      ]
    );
    await db.query(`UPDATE service_requests SET status = 'bidding' WHERE id = $1`, [
      inspection.request_id,
    ]);
    const requestRes = await db.query('SELECT homeowner_id FROM service_requests WHERE id = $1', [
      inspection.request_id,
    ]);
    return {
      bid: bidRes.rows[0] as Bid,
      requestId: inspection.request_id,
      homeownerId: requestRes.rows[0]?.homeowner_id as string,
    };
  });

  const enriched = await enrichBid(outcome.bid);
  emitToRequest(outcome.requestId, 'bid:new', enriched);
  await notifyUser(
    outcome.homeownerId,
    'Final quote ready',
    `Inspection done. Final quote ₱${amount.toFixed(2)}.`,
    {
      type: 'bid',
      requestId: outcome.requestId,
      smsText: `TechMatch: Inspection done. Final quote ₱${amount.toFixed(2)}. Reply ACCEPT ${outcome.bid.id}`,
    }
  );
  return enriched;
}


export async function listJobs(userId: string, role: Role) {
  return query(
    `SELECT j.*, r.title, r.category, r.address, u.name AS other_party
     FROM jobs j
     JOIN service_requests r ON r.id = j.request_id
     JOIN users u ON u.id = CASE WHEN $2 = 'technician' THEN j.homeowner_id ELSE j.technician_id END
     WHERE ($2 = 'admin' OR j.homeowner_id = $1 OR j.technician_id = $1)
     ORDER BY j.created_at DESC`,
    [userId, role]
  );
}

export async function getJob(id: string) {
  const job = await one<Job>('SELECT * FROM jobs WHERE id = $1', [id]);
  if (!job) throw new AppError(404, 'Job not found');
  return job;
}

export async function getJobForUser(id: string, actor: Actor) {
  await assertCanViewJob(actor, id);
  return getJob(id);
}

export async function updateJobStatus(
  jobId: string,
  userId: string,
  role: Role,
  target: string
) {
  const allowed: Record<string, string[]> = {
    in_progress: ['technician'],
    completed: ['technician'],
    cancelled: ['technician', 'homeowner'],
  };
  if (!allowed[target]?.includes(role)) throw new AppError(403, 'Cannot set that status');

  const outcome = await tx(async (db) => {
    const jobRes = await db.query('SELECT * FROM jobs WHERE id = $1', [jobId]);
    const job = jobRes.rows[0] as Job | undefined;
    if (!job) throw new AppError(404, 'Job not found');
    if (role === 'technician' && job.technician_id !== userId) {
      throw new AppError(403, 'Not your job');
    }
    if (role === 'homeowner' && job.homeowner_id !== userId) {
      throw new AppError(403, 'Not your job');
    }
    if (job.status === target) return { job, updated: job, changed: false };
    if (job.status === 'completed' || job.status === 'cancelled') {
      throw new AppError(409, 'Job is already closed');
    }

    const updatedRes = await db.query(
      `UPDATE jobs SET status = $2,
         started_at = CASE WHEN $2 = 'in_progress' THEN now() ELSE started_at END,
         completed_at = CASE WHEN $2 = 'completed' THEN now() ELSE completed_at END
       WHERE id = $1 RETURNING *`,
      [jobId, target]
    );
    await db.query('UPDATE service_requests SET status = $2 WHERE id = $1', [
      job.request_id,
      target === 'cancelled' ? 'cancelled' : target,
    ]);
    if (target === 'completed') {
      await db.query(
        'UPDATE technicians SET completed_jobs = completed_jobs + 1 WHERE user_id = $1',
        [job.technician_id]
      );
    }
    return { job, updated: updatedRes.rows[0] as Job, changed: true };
  });

  if (!outcome.changed) return outcome.updated;
  const { job, updated } = outcome;
  const recipient = role === 'technician' ? job.homeowner_id : job.technician_id;
  const labels: Record<string, string> = {
    in_progress: 'Work started',
    completed: 'Work completed',
    cancelled: 'Job cancelled',
  };
  await notifyUser(recipient, labels[target], `Job status: ${target}`, {
    type: 'job',
    requestId: job.request_id,
    smsText: `TechMatch: ${labels[target]} for job ${job.id}.`,
  });
  emitToRequest(job.request_id, 'job:updated', updated);
  emitToUser(job.homeowner_id, 'job:updated', updated);
  emitToUser(job.technician_id, 'job:updated', updated);
  return updated;
}


export async function createReview(reviewerId: string, input: any) {
  const job = await getJob(input.job_id);
  if (job.homeowner_id !== reviewerId) throw new AppError(403, 'Not your job');
  if (job.status !== 'completed') throw new AppError(409, 'You can only review a completed job');
  const sentiment = input.sentiment === 'good' || input.sentiment === 'poor' ? input.sentiment : null;
  const rating = sentiment ? (sentiment === 'good' ? 5 : 1) : Number(input.rating);
  if (!Number.isInteger(rating) || rating < 1 || rating > 5) {
    throw new AppError(400, 'Rating must be 1 to 5');
  }

  const review = await one(
    `INSERT INTO reviews(id, job_id, reviewer_id, technician_id, rating, sentiment, comment)
     VALUES($1,$2,$3,$4,$5,$6,$7) RETURNING *`,
    [newId(), job.id, reviewerId, job.technician_id, rating, sentiment, input.comment || '']
  );
  const ratings = await query<{ rating: number }>(
    'SELECT rating FROM reviews WHERE technician_id = $1',
    [job.technician_id]
  );
  const ratingValue = ratings.length
    ? Math.round((ratings.reduce((sum, row) => sum + Number(row.rating), 0) / ratings.length) * 10) / 10
    : 0;
  await query('UPDATE technicians SET rating = $2 WHERE user_id = $1', [
    job.technician_id,
    ratingValue,
  ]);
  const label = sentiment === 'good' ? 'Good performance' : sentiment === 'poor' ? 'Poor performance' : `${rating} star`;
  await notifyUser(job.technician_id, 'New review', `${label} from a homeowner.`, {
    type: 'review',
    requestId: job.request_id,
    smsText: `TechMatch: You received a ${label.toLowerCase()} review.`,
  });
  return review;
}

export async function listReviews(technicianId: string) {
  return query(
    `SELECT r.*, u.name AS reviewer_name FROM reviews r
     JOIN users u ON u.id = r.reviewer_id
     WHERE r.technician_id = $1 ORDER BY r.created_at DESC`,
    [technicianId]
  );
}


export async function registerDevice(userId: string, tokenInput: string) {
  const token = String(tokenInput ?? '').trim();
  if (!token || token.length > 4096) throw new AppError(400, 'Invalid device token');
  const existing = await one<{ user_id: string }>(
    'SELECT user_id FROM device_tokens WHERE token = $1',
    [token]
  );
  if (existing) {
    if (existing.user_id !== userId) {
      throw new AppError(409, 'Device token belongs to another account');
    }
    return one(
      'UPDATE device_tokens SET last_seen_at = now() WHERE token = $1 AND user_id = $2 RETURNING *',
      [token, userId]
    );
  }
  try {
    return await one(
      'INSERT INTO device_tokens(id, user_id, token) VALUES($1,$2,$3) RETURNING *',
      [newId(), userId, token]
    );
  } catch (err: any) {
    if (err?.code === '23505') {
      throw new AppError(409, 'Device token belongs to another account');
    }
    throw err;
  }
}

export async function heartbeat(userId: string) {
  await query('UPDATE device_tokens SET last_seen_at = now() WHERE user_id = $1', [userId]);
  return { ok: true };
}

export async function listNotifications(userId: string, limit = 50) {
  return query(
    'SELECT * FROM notifications WHERE user_id = $1 ORDER BY created_at DESC LIMIT $2',
    [userId, limit]
  );
}

export async function markNotificationRead(id: string, userId: string) {
  return one(
    'UPDATE notifications SET is_read = true WHERE id = $1 AND user_id = $2 RETURNING *',
    [id, userId]
  );
}

async function hasMessageThread(requestId: string, userA: string, userB: string) {
  return !!(await one(
    `SELECT 1 FROM messages
     WHERE request_id = $1
       AND ((sender_id = $2 AND receiver_id = $3) OR (sender_id = $3 AND receiver_id = $2))
     LIMIT 1`,
    [requestId, userA, userB]
  ));
}

export async function sendMessage(senderId: string, input: any) {
  const request = await getRequest(input.request_id);
  const body = String(input.body || '').trim();
  if (!body) throw new AppError(400, 'Message cannot be empty');
  if (body.length > MAX_MESSAGE_LENGTH) {
    throw new AppError(400, `Message is too long. Maximum ${MAX_MESSAGE_LENGTH} characters`);
  }

  const sender = await one<User>('SELECT * FROM users WHERE id = $1', [senderId]);
  let receiverId = '';

  if (sender?.role === 'homeowner') {
    if (request.homeowner_id !== senderId) throw new AppError(403, 'Not your request');
    if (input.technician_id) {
      if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(String(input.technician_id))) {
        throw new AppError(403, 'You are not part of this conversation');
      }
      const linked = await one(
        `SELECT 1 FROM bids
         WHERE request_id = $1 AND technician_id = $2
           AND status <> $3 AND status <> $4`,
        [request.id, input.technician_id, 'rejected', 'withdrawn']
      );
      const existingThread = await hasMessageThread(request.id, senderId, String(input.technician_id));
      if (!linked && !existingThread) throw new AppError(403, 'You are not part of this conversation');
      receiverId = input.technician_id;
    } else {
      const latestThread = await one<{ technician_id: string }>(
        `SELECT CASE WHEN sender_id = $2 THEN receiver_id ELSE sender_id END AS technician_id
         FROM messages
         WHERE request_id = $1 AND (sender_id = $2 OR receiver_id = $2)
         ORDER BY created_at DESC LIMIT 1`,
        [request.id, senderId]
      );
      receiverId =
        (
          await one<{ technician_id: string }>(
            "SELECT technician_id FROM jobs WHERE request_id = $1 AND status <> 'cancelled' LIMIT 1",
            [request.id]
          )
        )?.technician_id ||
        (
          await one<{ technician_id: string }>(
            "SELECT technician_id FROM bids WHERE request_id = $1 AND status = 'accepted' LIMIT 1",
            [request.id]
          )
        )?.technician_id ||
        latestThread?.technician_id ||
        '';
    }
  } else if (sender?.role === 'technician') {
    const bid = await one(
      `SELECT 1 FROM bids
       WHERE request_id = $1 AND technician_id = $2
         AND status NOT IN ('rejected','withdrawn')`,
      [request.id, senderId]
    );
    const existingThread = await hasMessageThread(request.id, senderId, request.homeowner_id);
    const openForInquiry = ['open', 'bidding', 'inspection'].includes(request.status);
    if (!bid && !existingThread && !openForInquiry) {
      throw new AppError(403, 'You are not part of this conversation');
    }
    receiverId = request.homeowner_id;
  } else {
    throw new AppError(403, 'You are not part of this conversation');
  }

  if (!receiverId || receiverId === senderId) {
    throw new AppError(400, 'No technician is assigned to this request yet');
  }

  const receiver = await one<User>('SELECT * FROM users WHERE id = $1', [receiverId]);
  if (!receiver) throw new AppError(404, 'Recipient not found');

  const message = await one<any>(
    `INSERT INTO messages(id, request_id, sender_id, receiver_id, body)
     VALUES($1,$2,$3,$4,$5) RETURNING *`,
    [newId(), request.id, senderId, receiverId, body]
  );

  const enriched = {
    ...message,
    sender_name: sender?.name || '',
    sender_avatar_url: sender?.avatar_url || '',
    receiver_name: receiver.name,
    receiver_avatar_url: receiver.avatar_url || '',
    request_title: request.title,
  };
  emitToUser(receiverId, 'message:new', enriched);
  emitToUser(senderId, 'message:new', enriched);
  await notifyUser(receiverId, `Message about ${request.title}`, body, {
    type: 'chat',
    requestId: request.id,
    smsText: `TechMatch message from ${sender?.name || 'a user'}: ${body.slice(0, 140)}`,
  });
  return enriched;
}

export async function listMessages(userId: string, requestId: string) {
  const request = await getRequest(requestId);
  const me = await one<User>('SELECT role FROM users WHERE id = $1', [userId]);
  const hasAnyMessages = await one('SELECT 1 FROM messages WHERE request_id = $1 LIMIT 1', [requestId]);
  const openForInquiry =
    me?.role === 'technician' &&
    !hasAnyMessages &&
    ['open', 'bidding', 'inspection'].includes(request.status);
  const allowed =
    request.homeowner_id === userId ||
    !!(await one(
      'SELECT 1 FROM bids WHERE request_id = $1 AND technician_id = $2',
      [requestId, userId]
    )) ||
    !!(await one(
      'SELECT 1 FROM messages WHERE request_id = $1 AND (sender_id = $2 OR receiver_id = $2) LIMIT 1',
      [requestId, userId]
    )) ||
    openForInquiry;
  if (!allowed) throw new AppError(403, 'You are not part of this conversation');

  return query(
    `SELECT m.*, s.name AS sender_name, s.avatar_url AS sender_avatar_url,
            r.name AS receiver_name, r.avatar_url AS receiver_avatar_url
     FROM messages m
     JOIN users s ON s.id = m.sender_id
     JOIN users r ON r.id = m.receiver_id
     WHERE m.request_id = $1 AND (m.sender_id = $2 OR m.receiver_id = $2)
     ORDER BY m.created_at ASC`,
    [requestId, userId]
  );
}

function conversationKey(userId: string, row: any) {
  const otherId = row.sender_id === userId ? row.receiver_id : row.sender_id;
  return `${row.request_id}:${otherId}`;
}

export async function listConversations(userId: string) {
  const rows = await query(
    `SELECT m.*, r.title AS request_title, s.name AS sender_name,
            s.avatar_url AS sender_avatar_url, t.name AS receiver_name,
            t.avatar_url AS receiver_avatar_url
     FROM messages m
     JOIN service_requests r ON r.id = m.request_id
     JOIN users s ON s.id = m.sender_id
     JOIN users t ON t.id = m.receiver_id
     WHERE m.sender_id = $1 OR m.receiver_id = $1
     ORDER BY m.created_at DESC`,
    [userId]
  );
  const latest = new Map<string, any>();
  rows.forEach((row: any) => {
    const key = conversationKey(userId, row);
    if (!latest.has(key)) latest.set(key, row);
  });

  const threads = Array.from(latest.entries()).map(([key, row]) => {
    const otherId = key.slice(key.indexOf(':') + 1);
    return {
      ...row,
      unread: rows.filter(
        (m: any) => conversationKey(userId, m) === key && m.receiver_id === userId && !m.is_read
      ).length,
      otherId,
    };
  });

  const me = await one<User>('SELECT * FROM users WHERE id = $1', [userId]);
  const bids = await query<any>(
    `SELECT b.request_id, b.technician_id, b.status, r.title AS request_title, r.homeowner_id,
            h.name AS homeowner_name, h.avatar_url AS homeowner_avatar_url,
            t.name AS technician_name, t.avatar_url AS technician_avatar_url
     FROM bids b
     JOIN service_requests r ON r.id = b.request_id
     JOIN users h ON h.id = r.homeowner_id
     JOIN users t ON t.id = b.technician_id
     WHERE b.technician_id = $1 OR r.homeowner_id = $1
     ORDER BY b.created_at DESC`,
    [userId]
  );

  bids.forEach((bid) => {
    if (bid.status === 'rejected' || bid.status === 'withdrawn') return;
    const homeowner = userId === bid.homeowner_id;
    const otherId = homeowner ? bid.technician_id : bid.homeowner_id;
    const otherName = homeowner ? bid.technician_name : bid.homeowner_name;
    const otherAvatar = homeowner ? bid.technician_avatar_url : bid.homeowner_avatar_url;
    const key = `${bid.request_id}:${otherId}`;
    if (threads.some((thread) => conversationKey(userId, thread) === key)) return;
    threads.push({
      id: `thread-${bid.request_id}-${otherId}`,
      request_id: bid.request_id,
      sender_id: otherId,
      receiver_id: userId,
      sender_name: otherName,
      sender_avatar_url: otherAvatar,
      receiver_name: me?.name || '',
      receiver_avatar_url: me?.avatar_url || '',
      request_title: bid.request_title,
      body: '',
      created_at: '',
      unread: 0,
      otherId,
    });
  });

  return threads;
}

export async function markMessageRead(id: string, userId: string) {
  return one(
    'UPDATE messages SET is_read = true WHERE id = $1 AND receiver_id = $2 RETURNING *',
    [id, userId]
  );
}
