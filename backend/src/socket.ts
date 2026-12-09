import http from 'http';
import { Server } from 'socket.io';
import { assertCanViewRequest } from './authz';
import { config } from './config';
import { query } from './db';
import { verifyToken } from './utils';

let io: Server | null = null;
const connections = new Map<string, { count: number; lastSeenAt: number }>();
const allowedOrigins = new Set(config.corsOrigins);

function originAllowed(origin?: string) {
  return !origin || allowedOrigins.has(origin.replace(/\/$/, ''));
}

export function initSockets(server: http.Server) {
  io = new Server(server, {
    cors: {
      origin: (origin: string | undefined, callback: (err: Error | null, allow?: boolean) => void) => {
        if (originAllowed(origin)) return callback(null, true);
        callback(new Error('Origin not allowed'));
      },
      methods: ['GET', 'POST'],
      credentials: false,
    },
    path: '/socket.io',
  });

  io.on('connection', (socket) => {
    try {
      const user = verifyToken(String(socket.handshake.auth?.token || ''));
      const room = `user:${user.id}`;
      socket.join(room);
      socket.data.userId = user.id;
      socket.data.role = user.role;
      const presence = connections.get(user.id) || { count: 0, lastSeenAt: Date.now() };
      presence.count += 1;
      presence.lastSeenAt = Date.now();
      connections.set(user.id, presence);
      void query('UPDATE device_tokens SET last_seen_at = now() WHERE user_id = $1', [user.id]).catch(
        () => {}
      );

      socket.on(
        'join-request',
        async (requestId: string, ack?: (result: { ok: boolean; error?: string }) => void) => {
          const reply = (ok: boolean, error?: string) => {
            if (typeof ack === 'function') ack({ ok, error });
            else if (!ok) socket.emit('join-request:error', { error });
          };
          try {
            await assertCanViewRequest(user, String(requestId || ''));
            socket.join(`request:${requestId}`);
            reply(true);
          } catch (err: any) {
            reply(false, err?.message || 'Could not verify access');
          }
        }
      );

      socket.on('presence:ping', () => {
        const current = connections.get(user.id);
        if (current) current.lastSeenAt = Date.now();
        void query('UPDATE device_tokens SET last_seen_at = now() WHERE user_id = $1', [user.id]).catch(
          () => {}
        );
      });

      socket.on('disconnect', () => {
        const current = connections.get(user.id);
        if (!current) return;
        current.count = Math.max(0, current.count - 1);
        current.lastSeenAt = Date.now();
        if (current.count === 0) connections.delete(user.id);
        else connections.set(user.id, current);
      });
    } catch {
      socket.disconnect(true);
    }
  });
}

export function emitToUser(userId: string, event: string, payload: any) {
  io?.to(`user:${userId}`).emit(event, payload);
}

export function emitToRequest(requestId: string, event: string, payload: any) {
  io?.to(`request:${requestId}`).emit(event, payload);
}

export function isUserOnline(userId: string) {
  const presence = connections.get(userId);
  return (
    !!presence &&
    presence.count > 0 &&
    Date.now() - presence.lastSeenAt <= config.offlineAfterMinutes * 60_000
  );
}
