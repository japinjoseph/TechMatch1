import crypto from 'crypto';
import { mkdir, writeFile } from 'fs/promises';
import path from 'path';
import { removeMediaFile } from './media';
import { AppError } from './utils';

const MIME_EXTENSIONS: Record<string, string> = {
  'image/jpeg': 'jpg',
  'image/png': 'png',
  'image/webp': 'webp',
  'image/gif': 'gif',
};
const MAX_BYTES = 8_000_000;

function uploadsDir() {
  return path.join(__dirname, '..', 'public', 'uploads');
}

export async function saveImage(
  prefix: string,
  dataUrl: string,
  maxBytes = MAX_BYTES
): Promise<string> {
  const match = /^data:(image\/(?:jpeg|png|webp|gif));base64,([A-Za-z0-9+/]+={0,2})$/.exec(
    String(dataUrl || '').trim()
  );
  if (!match) {
    throw new AppError(400, 'Picture must be a JPEG, PNG, WebP or GIF image');
  }
  const bytes = Buffer.from(match[2], 'base64');
  const limit = maxBytes || MAX_BYTES;
  if (!bytes.length || bytes.length > limit) {
    throw new AppError(400, `Picture must be smaller than ${Math.round(limit / 1_000_000 * 10) / 10} MB`);
  }
  const directory = uploadsDir();
  await mkdir(directory, { recursive: true });
  const safePrefix = String(prefix).replace(/[^A-Za-z0-9-]/g, '').slice(0, 60) || 'image';
  const filename = `${safePrefix}-${crypto.randomUUID()}.${MIME_EXTENSIONS[match[1]]}`;
  await writeFile(path.join(directory, filename), bytes);
  return `/uploads/${filename}`;
}

export async function saveAvatar(userId: string, dataUrl: string): Promise<string> {
  return saveImage(userId, dataUrl);
}

export async function removeAvatar(avatarUrl: string | null | undefined): Promise<void> {
  await removeMediaFile(avatarUrl);
}
