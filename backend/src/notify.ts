import { config } from './config';
import { one, query } from './db';
import { sendSms } from './sms';
import { emitToUser, isUserOnline } from './socket';
import { newId } from './utils';

type NotifyOptions = {
  type?: string;
  requestId?: string;
  smsText?: string;
  forceSms?: boolean;
};

export async function notifyUser(
  userId: string,
  title: string,
  body: string,
  options: NotifyOptions = {}
) {
  const inserted = await one<any>(
    `INSERT INTO notifications(id, user_id, request_id, title, body, type)
     VALUES($1,$2,$3,$4,$5,$6) RETURNING *`,
    [newId(), userId, options.requestId || null, title, body, options.type || 'info']
  );

  emitToUser(userId, 'notification', inserted);

  const user = await one<{ phone: string; sms_enabled: boolean; sms_number: string }>(
    'SELECT phone, sms_enabled, sms_number FROM users WHERE id = $1',
    [userId]
  );
  const device = await one<{ token: string; last_seen_at: string }>(
    `SELECT token, last_seen_at FROM device_tokens
     WHERE user_id = $1 AND last_seen_at > $2
     ORDER BY last_seen_at DESC LIMIT 1`,
    [userId, new Date(Date.now() - config.offlineAfterMinutes * 60_000).toISOString()]
  );

  const online = isUserOnline(userId);
  const fresh = !!device;

  let via = 'none';
  if (online || (fresh && !options.forceSms)) {
    via = online && fresh ? 'both' : 'push';
  }

  if (user?.sms_enabled !== false && (options.forceSms || !online || !fresh)) {
    const recipient = user?.sms_number || user?.phone;
    if (recipient) {
      const sent = await sendSms(recipient, options.smsText || `${title}: ${body}`);
      if (sent) via = via === 'push' || via === 'both' ? 'both' : 'sms';
    }
  }

  const updated = await one<any>(
    'UPDATE notifications SET delivered_via = $1 WHERE id = $2 RETURNING *',
    [via, inserted.id]
  );
  emitToUser(userId, 'notification', updated);
  return updated;
}
