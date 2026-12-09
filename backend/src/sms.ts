import { config } from './config';
import { query } from './db';

let twilioClient: any = null;

function safeLogMessage(message: string) {
  return String(message || '').replace(/(verification code is\s+)\d{6}/i, '$1******');
}

function getTwilio() {
  if (!twilioClient) {
    const Twilio = require('twilio');
    twilioClient = new Twilio(config.twilio.sid, config.twilio.token);
  }
  return twilioClient;
}

function normalizePh(phone: string) {
  const digits = String(phone || '').replace(/[^\d+]/g, '');
  if (digits.startsWith('+')) return digits;
  if (digits.startsWith('63')) return '+' + digits;
  if (digits.startsWith('0')) return '+63' + digits.slice(1);
  return digits;
}

async function sendSemaphore(phone: string, message: string) {
  if (!config.semaphore.apiKey) throw new Error('SEMAPHORE_API_KEY is missing');
  const body = new URLSearchParams({
    apikey: config.semaphore.apiKey,
    number: normalizePh(phone),
    message,
  });
  if (config.semaphore.senderName) body.set('sendername', config.semaphore.senderName);
  const res = await fetch('https://api.semaphore.co/api/v4/messages', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body,
  });
  const data: any = await res.json().catch(() => null);
  const failed =
    !res.ok ||
    !Array.isArray(data) ||
    data.length === 0 ||
    data.some((row: any) => row?.status === 'Failed' || row?.error);
  if (failed) throw new Error(`Semaphore error: ${JSON.stringify(data)}`);
}

async function sendTextbelt(phone: string, message: string) {
  const body = new URLSearchParams({
    phone: normalizePh(phone),
    message,
    key: config.textbelt.key,
  });
  const res = await fetch('https://textbelt.com/text', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body,
  });
  const data: any = await res.json().catch(() => null);
  if (!res.ok || !data?.success) {
    throw new Error(`Textbelt error: ${data?.error || res.status}`);
  }
}

export async function sendSms(phone: string, message: string): Promise<boolean> {
  const provider = config.smsProvider;
  let status = 'sent';

  try {
    if (provider === 'twilio') {
      if (!config.twilio.sid || !config.twilio.token || !config.twilio.from) {
        throw new Error('Twilio credentials are incomplete');
      }
      await getTwilio().messages.create({
        body: message,
        from: config.twilio.from,
        to: phone,
      });
    } else if (provider === 'semaphore') {
      await sendSemaphore(phone, message);
    } else if (provider === 'textbelt') {
      await sendTextbelt(phone, message);
    } else {
      console.log(`[sms:${provider}] -> ${phone}: ${safeLogMessage(message)}`);
    }
  } catch (err: any) {
    status = 'failed';
    console.error(`[sms] failed to ${phone}:`, err.message);
  }

  await query(
    'INSERT INTO sms_logs(phone, direction, message, status, provider) VALUES($1,$2,$3,$4,$5)',
    [phone, 'out', safeLogMessage(message), status, provider]
  );
  return status === 'sent';
}

export async function logInboundSms(phone: string, message: string) {
  await query(
    'INSERT INTO sms_logs(phone, direction, message, status, provider) VALUES($1,$2,$3,$4,$5)',
    [phone, 'in', message, 'received', config.smsProvider]
  );
}
