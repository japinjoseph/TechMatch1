import dotenv from 'dotenv';
dotenv.config();

export const config = {
  port: Number(process.env.PORT || 3000),
  databaseUrl:
    process.env.DATABASE_URL ||
    'postgres://techmatch:techmatch@localhost:5432/techmatch',
  jwtSecret: process.env.JWT_SECRET || 'dev-only-secret-change-me',
  otpSecret: process.env.OTP_SECRET || process.env.JWT_SECRET || 'dev-only-secret-change-me',
  exposeDevOtp: process.env.EXPOSE_DEV_OTP === '1' && process.env.NODE_ENV !== 'production',
  smsProvider: process.env.SMS_PROVIDER || 'log',
  twilio: {
    sid: process.env.TWILIO_ACCOUNT_SID || '',
    token: process.env.TWILIO_AUTH_TOKEN || '',
    from: process.env.TWILIO_FROM_NUMBER || '',
  },
  semaphore: {
    apiKey: process.env.SEMAPHORE_API_KEY || '',
    senderName: process.env.SEMAPHORE_SENDER_NAME || '',
  },
  textbelt: {
    key: process.env.TEXTBELT_KEY || 'textbelt',
  },
  smsWebhookSecret: process.env.SMS_WEBHOOK_SECRET || '',
  publicBaseUrl: process.env.PUBLIC_BASE_URL || process.env.RENDER_EXTERNAL_URL || '',
  corsOrigins: (process.env.CORS_ORIGINS ||
    (process.env.NODE_ENV === 'production' ? process.env.RENDER_EXTERNAL_URL || '' : 'http://localhost:3000'))
    .split(',')
    .map((origin) => origin.trim().replace(/\/$/, ''))
    .filter(Boolean),
  offlineAfterMinutes: Number(process.env.DEVICE_OFFLINE_AFTER_MIN || 2),
  pushFallbackAfterSec: Number(process.env.PUSH_FALLBACK_AFTER_SEC || 30),
  isProduction: process.env.NODE_ENV === 'production',
};
