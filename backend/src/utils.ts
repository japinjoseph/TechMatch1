import { createHmac, randomUUID, timingSafeEqual } from 'crypto';
import { NextFunction, Request, Response } from 'express';
import jwt from 'jsonwebtoken';
import { config } from './config';
import { one, query } from './db';
import { AuthUser, Role } from './types';

declare global {
  namespace Express {
    interface Request {
      rawBody?: Buffer;
    }
  }
}

const SMS_WEBHOOK_MAX_AGE_MS = 5 * 60 * 1000;

export class AppError extends Error {
  status: number;
  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

type Handler = (req: Request, res: Response, next: NextFunction) => any;

export const wrap =
  (fn: Handler) =>
  (req: Request, res: Response, next: NextFunction) =>
    Promise.resolve(fn(req, res, next)).catch(next);

export const newId = () => randomUUID();

export function ok(res: Response, data: any, status = 200) {
  res.status(status).json(data);
}

export function requireFields(body: any, fields: string[]) {
  for (const field of fields) {
    if (body?.[field] === undefined || body?.[field] === null || body?.[field] === '') {
      throw new AppError(400, `Missing required field: ${field}`);
    }
  }
}

export function signToken(user: AuthUser): string {
  return jwt.sign({ role: user.role, phone: user.phone }, config.jwtSecret, {
    subject: user.id,
    expiresIn: '30d',
  });
}

export function verifyToken(token: string): AuthUser {
  try {
    const payload = jwt.verify(token, config.jwtSecret) as jwt.JwtPayload;
    return {
      id: String(payload.sub),
      role: payload.role as Role,
      phone: String(payload.phone || ''),
    };
  } catch {
    throw new AppError(401, 'Invalid or expired token');
  }
}

export function finiteNumber(value: any, label: string): number {
  const n = Number(value);
  if (!Number.isFinite(n) || n <= 0) throw new AppError(400, `${label} must be a positive number`);
  return n;
}

export function parseSmsCommand(text: string) {
  const parts = String(text || '').trim().split(/\s+/);
  if (!parts.length || !parts[0]) return null;
  return { command: parts[0].toUpperCase(), args: parts.slice(1) };
}

export function safeEqualHex(left: string, right: string) {
  const a = Buffer.from(left.toLowerCase(), 'hex');
  const b = Buffer.from(right.toLowerCase(), 'hex');
  return a.length === b.length && timingSafeEqual(a, b);
}

async function markSmsWebhookSeen(key: string) {
  await query('DELETE FROM webhook_events WHERE expires_at <= now()');
  const nonce = randomUUID();
  await query(
    `INSERT INTO webhook_events(key, owner_nonce, expires_at)
     VALUES($1, $2, now() + interval '10 minutes')
     ON CONFLICT (key) DO NOTHING`,
    [key, nonce]
  );
  const stored = await one<{ owner_nonce: string }>(
    'SELECT owner_nonce FROM webhook_events WHERE key = $1',
    [key]
  );
  if (!stored || stored.owner_nonce !== nonce) throw new AppError(400, 'Duplicate SMS webhook');
}

export async function consumeRateLimit(key: string, max: number, windowMs: number) {
  const resetAt = new Date(Date.now() + windowMs).toISOString();
  await query('DELETE FROM rate_limits WHERE reset_at <= now()');
  const row = await one<{ count: number }>(
    `INSERT INTO rate_limits(key, count, reset_at) VALUES($1, 1, $2)
     ON CONFLICT (key) DO UPDATE SET count = rate_limits.count + 1
     RETURNING count`,
    [key, resetAt]
  );
  return Number(row?.count || 0) <= max;
}

export async function verifySmsWebhook(req: Request): Promise<string> {
  const body = req.body || {};

  if (config.twilio.token) {
    const signature = String(req.get('X-Twilio-Signature') || '');
    if (!signature) throw new AppError(401, 'Missing SMS webhook signature');
    const base = config.publicBaseUrl.replace(/\/$/, '');
    const url = base
      ? base + req.originalUrl
      : `${req.protocol}://${req.get('host') || ''}${req.originalUrl}`;
    let valid = false;
    try {
      valid = !!require('twilio').validateRequest(config.twilio.token, signature, url, body);
    } catch {
      valid = false;
    }
    if (!valid) throw new AppError(401, 'Invalid SMS webhook signature');
    const replayKey = String(
      body.MessageSid ||
        body.message_sid ||
        createHmac('sha256', config.twilio.token).update(signature + JSON.stringify(body)).digest('hex')
    );
    await markSmsWebhookSeen('twilio:' + replayKey);
    return 'twilio';
  }

  if (!config.smsWebhookSecret) {
    throw new AppError(503, 'SMS webhook is not configured');
  }
  const signature = String(req.get('X-TechMatch-Signature') || '');
  const match = /^v1=(\d+)\.([a-f0-9]+)\.([a-f0-9]{64})$/i.exec(signature);
  if (!match) throw new AppError(401, 'Invalid SMS webhook signature format');
  const [, rawTimestamp, nonce, digest] = match;
  const timestamp = Number(rawTimestamp);
  if (!Number.isFinite(timestamp) || Math.abs(Date.now() - timestamp) > SMS_WEBHOOK_MAX_AGE_MS) {
    throw new AppError(401, 'Stale SMS webhook');
  }
  const raw = req.rawBody || Buffer.from(JSON.stringify(body));
  const expected = createHmac('sha256', config.smsWebhookSecret)
    .update(`${rawTimestamp}.${nonce}.`)
    .update(raw)
    .digest('hex');
  if (!safeEqualHex(expected, digest)) throw new AppError(401, 'Invalid SMS webhook signature');
  await markSmsWebhookSeen('hmac:' + nonce);
  return 'hmac';
}
