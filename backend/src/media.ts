import crypto from 'crypto';
import { mkdir, rm, writeFile } from 'fs/promises';
import path from 'path';
import { AppError } from './utils';

const EXTENSIONS: Record<string, string> = {
  'image/jpeg': 'jpg',
  'image/png': 'png',
  'image/webp': 'webp',
  'image/gif': 'gif',
  'video/mp4': 'mp4',
  'video/webm': 'webm',
  'video/quicktime': 'mov',
};

export type UploadedFile = {
  buffer: Buffer;
  mimetype: string;
  originalname?: string;
  size?: number;
};

export type SavedMedia = {
  url: string;
  mime: string;
  size: number;
  durationSec: number;
};

function uploadsDir() {
  return path.join(__dirname, '..', 'public', 'uploads');
}

export function videoMime(mime: string): boolean {
  return mime === 'video/mp4' || mime === 'video/webm' || mime === 'video/quicktime';
}

export function mp4DurationSeconds(buffer: Buffer): number | null {
  const needle = Buffer.from('mvhd');
  let from = 0;
  while (from + 4 <= buffer.length) {
    const index = buffer.indexOf(needle, from);
    if (index < 0) return null;
    const version = buffer[index + 4];
    if (version === 0 && index + 24 <= buffer.length) {
      const timescale = buffer.readUInt32BE(index + 16);
      const duration = buffer.readUInt32BE(index + 20);
      if (timescale > 0) return duration / timescale;
    }
    if (version === 1 && index + 36 <= buffer.length) {
      const timescale = buffer.readUInt32BE(index + 24);
      const duration = Number(buffer.readBigUInt64BE(index + 28));
      if (timescale > 0) return duration / timescale;
    }
    from = index + 4;
  }
  return null;
}

export async function saveUploadedFile(
  prefix: string,
  file: UploadedFile,
  kind: 'image' | 'video',
  maxBytes: number
): Promise<SavedMedia> {
  const mime = String(file?.mimetype || '');
  const extension = EXTENSIONS[mime];
  const isVideo = videoMime(mime);
  if (!extension || (kind === 'video') !== isVideo) {
    throw new AppError(400, kind === 'video' ? 'Use an MP4, WebM or MOV video' : 'Picture must be a JPEG, PNG, WebP or GIF image');
  }
  const bytes = file?.buffer;
  if (!Buffer.isBuffer(bytes) || !bytes.length || bytes.length > maxBytes) {
    throw new AppError(400, `${kind === 'video' ? 'Video' : 'Picture'} must be smaller than ${Math.round(maxBytes / 1_000_000)} MB`);
  }

  let durationSec = 0;
  if (isVideo && (mime === 'video/mp4' || mime === 'video/quicktime')) {
    const detected = mp4DurationSeconds(bytes);
    if (detected !== null) {
      durationSec = Math.round(detected);
      if (detected > 61) throw new AppError(400, 'Video must be 1 minute or less');
    }
  }

  const safePrefix = String(prefix).replace(/[^A-Za-z0-9-]/g, '').slice(0, 60) || 'media';
  const filename = `${safePrefix}-${crypto.randomUUID()}.${extension}`;
  await mkdir(uploadsDir(), { recursive: true });
  await writeFile(path.join(uploadsDir(), filename), bytes);
  return {
    url: `/uploads/${filename}`,
    mime,
    size: bytes.length,
    durationSec,
  };
}

export async function removeMediaFile(url: string | null | undefined): Promise<void> {
  if (!url || !url.startsWith('/uploads/')) return;
  const filename = path.basename(url);
  if (!/^[A-Za-z0-9-]+\.(jpg|png|webp|gif|mp4|webm|mov)$/i.test(filename)) return;
  await rm(path.join(uploadsDir(), filename), { force: true });
}
