import http from 'http';
import path from 'path';
import express, { NextFunction, Request, Response } from 'express';
import cors from 'cors';
import { config } from './config';
import { pool } from './db';
import { registerRoutes } from './routes';
import { initSockets } from './socket';
import { AppError } from './utils';

const DEFAULT_JSON_LIMIT = '256kb';
const UPLOAD_JSON_LIMIT = '17mb';

async function main() {
  await pool.query('SELECT 1');
  console.log('[db] connected');

  const app = express();
  const captureRawBody = (req: Request, _res: Response, buffer: Buffer) => {
    req.rawBody = buffer;
  };
  const allowedOrigins = new Set(config.corsOrigins);
  const smallJson = express.json({ limit: DEFAULT_JSON_LIMIT, verify: captureRawBody });
  const uploadJson = express.json({ limit: UPLOAD_JSON_LIMIT, verify: captureRawBody });

  app.disable('x-powered-by');
  app.use(
    cors({
      origin: (origin, callback) => {
        if (!origin || allowedOrigins.has(origin.replace(/\/$/, ''))) return callback(null, true);
        callback(new AppError(403, 'Origin not allowed'));
      },
      methods: ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS'],
      allowedHeaders: ['Content-Type', 'Authorization'],
      maxAge: 600,
      credentials: false,
    })
  );
  app.use((_req, res, next) => {
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('X-Frame-Options', 'DENY');
    res.setHeader('Referrer-Policy', 'no-referrer');
    res.setHeader('Cross-Origin-Opener-Policy', 'same-origin');
    res.setHeader('Cross-Origin-Resource-Policy', 'same-origin');
    res.setHeader('Permissions-Policy', 'camera=(), microphone=(), geolocation=(), payment=()');
    res.setHeader(
      'Content-Security-Policy',
      "default-src 'self'; script-src 'self' 'unsafe-inline' https://unpkg.com; style-src 'self' 'unsafe-inline' https://unpkg.com; " +
        "img-src 'self' data: blob: https://unpkg.com; font-src 'self' data: https://unpkg.com; connect-src 'self' ws: wss:; " +
        "object-src 'none'; base-uri 'self'; frame-ancestors 'none'"
    );
    if (config.isProduction && (_req.secure || _req.get('x-forwarded-proto') === 'https')) {
      res.setHeader('Strict-Transport-Security', 'max-age=31536000; includeSubDomains');
    }
    next();
  });
  app.use((req, res, next) => {
    const upload =
      (req.method === 'POST' && req.path === '/api/requests') ||
      (req.method === 'PUT' && ['/api/me/profile', '/api/technicians/me'].includes(req.path)) ||
      (req.method === 'PATCH' && /^\/api\/requests\/[^/]+$/.test(req.path));
    return (upload ? uploadJson : smallJson)(req, res, next);
  });
  app.use(express.urlencoded({ extended: false, limit: DEFAULT_JSON_LIMIT, verify: captureRawBody }));
  app.use(express.static(path.join(__dirname, '..', 'public')));

  app.get('/health', (_req, res) => res.json({ ok: true, service: 'techmatch' }));
  registerRoutes(app);

  app.use((err: any, _req: Request, res: Response, next: NextFunction) => {
    if (res.headersSent) return next(err);
    if (err?.type === 'entity.too.large' || err?.status === 413) {
      res.status(413).json({ error: 'Payload too large' });
      return;
    }
    if (err?.type === 'entity.parse.failed') {
      res.status(400).json({ error: 'Invalid JSON body' });
      return;
    }
    if (err?.name === 'MulterError') {
      if (err.code === 'LIMIT_FILE_SIZE') {
        res.status(413).json({ error: 'File too large' });
      } else {
        res.status(400).json({
          error: err.code === 'LIMIT_FILE_COUNT' ? 'Too many files' : 'Invalid upload',
        });
      }
      return;
    }
    const status =
      err instanceof AppError
        ? err.status
        : Number.isInteger(err?.status) && err.status >= 400 && err.status < 500
          ? err.status
          : 500;
    if (status >= 500) {
      console.error('[error]', err);
      res.status(500).json({ error: 'Internal server error' });
      return;
    }
    res.status(status).json({ error: err?.message || 'Bad request' });
  });

  const server = http.createServer(app);
  initSockets(server);

  server.listen(config.port, () => {
    console.log(`[api] http://localhost:${config.port}`);
    console.log(`[sms] provider = ${config.smsProvider}`);
  });
}

main().catch((err) => {
  console.error('[startup]', err);
  process.exit(1);
});
