import express, { Express } from 'express';
import multer from 'multer';
import { auth, currentUser, roles } from './middleware';
import { handleInboundSms } from './smsCommands';
import * as svc from './services';
import { AppError, consumeRateLimit, ok, requireFields, verifySmsWebhook, wrap } from './utils';

export function registerRoutes(app: Express) {
  const api = express.Router();
  const upload = multer({
    storage: multer.memoryStorage(),
    limits: { fileSize: 30_000_000, files: 6, fields: 20 },
  });
  const requestUpload = upload.fields([
    { name: 'photos', maxCount: 5 },
    { name: 'video', maxCount: 1 },
  ]);

  function requestInput(req: express.Request): any {
    const body: any = { ...req.body };
    if (typeof body.needs_inspection === 'string') {
      body.needs_inspection = body.needs_inspection === 'true';
    }
    const files = (req as any).files as Record<string, Express.Multer.File[]> | undefined;
    if (files?.photos?.length) {
      body.photoFiles = files.photos.map((file) => ({
        buffer: file.buffer,
        mimetype: file.mimetype,
        originalname: file.originalname,
        size: file.size,
      }));
    }
    if (files?.video?.length) {
      const file = files.video[0];
      body.videoFile = {
        buffer: file.buffer,
        mimetype: file.mimetype,
        originalname: file.originalname,
        size: file.size,
      };
    }
    return body;
  }

  api.post(
    '/auth/request-otp',
    wrap(async (req, res) => {
      requireFields(req.body, ['phone']);
      ok(res, await svc.requestOtp(req.body));
    })
  );

  api.post(
    '/auth/verify-otp',
    wrap(async (req, res) => {
      requireFields(req.body, ['phone', 'code']);
      ok(res, await svc.verifyOtp(req.body.phone, req.body.code));
    })
  );

  api.post(
    '/auth/register',
    wrap(async (req, res) => {
      requireFields(req.body, ['phone', 'name', 'password', 'role']);
      ok(res, await svc.register(req.body), 201);
    })
  );

  api.post(
    '/auth/login',
    wrap(async (req, res) => {
      requireFields(req.body, ['phone', 'password']);
      ok(res, await svc.loginWithPassword(req.body.phone, req.body.password));
    })
  );

  api.post(
    '/auth/password-reset/request',
    wrap(async (req, res) => {
      requireFields(req.body, ['phone']);
      ok(res, await svc.requestPasswordReset(req.body));
    })
  );

  api.post(
    '/auth/password-reset/verify',
    wrap(async (req, res) => {
      requireFields(req.body, ['phone', 'code']);
      ok(res, await svc.loginWithResetCode(req.body.phone, req.body.code));
    })
  );

  api.post(
    '/auth/password-reset/confirm',
    wrap(async (req, res) => {
      requireFields(req.body, ['phone', 'code', 'new_password']);
      ok(res, await svc.resetPasswordWithCode(req.body));
    })
  );

  api.put(
    '/me/password',
    auth,
    wrap(async (req, res) => {
      requireFields(req.body, ['new_password']);
      ok(res, await svc.changePassword(currentUser(req).id, req.body));
    })
  );

  api.get(
    '/auth/me',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.me(currentUser(req).id));
    })
  );

  api.put(
    '/me/profile',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.updateMyProfile(currentUser(req).id, req.body));
    })
  );

  api.get(
    '/users/:id',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.getPublicProfile(req.params.id));
    })
  );

  api.get(
    '/technicians',
    wrap(async (req, res) => {
      ok(res, await svc.listTechnicians(String(req.query.skill || ''), String(req.query.search || '')));
    })
  );

  api.get(
    '/technicians/me',
    auth,
    roles('technician'),
    wrap(async (req, res) => {
      ok(res, await svc.getProfile(currentUser(req).id));
    })
  );

  api.put(
    '/technicians/me',
    auth,
    roles('technician'),
    wrap(async (req, res) => {
      ok(res, await svc.upsertProfile(currentUser(req).id, req.body));
    })
  );

  api.get(
    '/technicians/:id',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.getTechnicianProfile(req.params.id));
    })
  );

  api.post(
    '/technicians/availability',
    auth,
    roles('technician'),
    wrap(async (req, res) => {
      requireFields(req.body, ['available']);
      ok(res, await svc.setAvailability(currentUser(req).id, !!req.body.available));
    })
  );

  api.get(
    '/technicians/:id/reviews',
    wrap(async (req, res) => {
      ok(res, await svc.listReviews(req.params.id));
    })
  );

  api.post(
    '/requests',
    auth,
    roles('homeowner'),
    requestUpload,
    wrap(async (req, res) => {
      const body = requestInput(req);
      requireFields(body, ['category', 'title']);
      ok(res, await svc.createRequest(currentUser(req).id, body), 201);
    })
  );

  api.get(
    '/requests',
    auth,
    wrap(async (req, res) => {
      const user = currentUser(req);
      ok(
        res,
        await svc.listRequests({
          userId: user.id,
          role: user.role,
          status: String(req.query.status || '') || undefined,
          category: String(req.query.category || '') || undefined,
          scope: String(req.query.scope || '') || undefined,
        })
      );
    })
  );

  api.get(
    '/requests/:id',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.getRequestForUser(req.params.id, currentUser(req)));
    })
  );

  api.get(
    '/requests/:id/comments',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.listRequestComments(req.params.id, currentUser(req)));
    })
  );

  api.post(
    '/requests/:id/comments',
    auth,
    roles('technician'),
    wrap(async (req, res) => {
      ok(res, await svc.addRequestComment(req.params.id, currentUser(req).id, req.body), 201);
    })
  );

  api.patch(
    '/requests/:id/status',
    auth,
    wrap(async (req, res) => {
      requireFields(req.body, ['status']);
      const user = currentUser(req);
      ok(res, await svc.updateRequestStatus(req.params.id, req.body.status, user.id, user.role));
    })
  );

  api.patch(
    '/requests/:id',
    auth,
    requestUpload,
    wrap(async (req, res) => {
      const user = currentUser(req);
      ok(res, await svc.updateRequest(req.params.id, user.id, user.role, requestInput(req)));
    })
  );

  api.delete(
    '/requests/:id',
    auth,
    wrap(async (req, res) => {
      const user = currentUser(req);
      ok(res, await svc.deleteRequest(req.params.id, user.id, user.role));
    })
  );

  api.get(
    '/requests/:id/bids',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.listBids({ requestId: req.params.id }, currentUser(req)));
    })
  );

  api.get(
    '/requests/:id/inspections',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.listInspections(req.params.id, undefined, undefined, currentUser(req)));
    })
  );

  api.post(
    '/bids',
    auth,
    roles('technician'),
    wrap(async (req, res) => {
      requireFields(req.body, ['request_id', 'amount']);
      ok(res, await svc.placeBid(currentUser(req).id, req.body), 201);
    })
  );

  api.get(
    '/bids',
    auth,
    wrap(async (req, res) => {
      const user = currentUser(req);
      ok(
        res,
        await svc.listBids(
          {
            requestId: String(req.query.request_id || '') || undefined,
            technicianId:
              user.role === 'technician'
                ? String(req.query.technician_id || user.id)
                : undefined,
          },
          user
        )
      );
    })
  );

  api.post(
    '/bids/:id/accept',
    auth,
    roles('homeowner'),
    wrap(async (req, res) => {
      ok(res, await svc.acceptBid(req.params.id, currentUser(req).id));
    })
  );

  api.post(
    '/bids/:id/reject',
    auth,
    roles('homeowner'),
    wrap(async (req, res) => {
      ok(res, await svc.rejectBid(req.params.id, currentUser(req).id));
    })
  );

  api.post(
    '/bids/:id/withdraw',
    auth,
    roles('technician'),
    wrap(async (req, res) => {
      ok(res, await svc.withdrawBid(req.params.id, currentUser(req).id));
    })
  );

  api.get(
    '/inspections',
    auth,
    wrap(async (req, res) => {
      const user = currentUser(req);
      ok(
        res,
        await svc.listInspections(
          String(req.query.request_id || '') || undefined,
          user.role === 'technician' ? user.id : undefined,
          user.role === 'homeowner' ? user.id : undefined,
          user
        )
      );
    })
  );

  api.post(
    '/inspections/:id/complete',
    auth,
    roles('technician'),
    wrap(async (req, res) => {
      requireFields(req.body, ['final_amount']);
      ok(
        res,
        await svc.completeInspection(
          req.params.id,
          currentUser(req).id,
          req.body.notes || '',
          req.body.final_amount
        )
      );
    })
  );

  api.get(
    '/jobs',
    auth,
    wrap(async (req, res) => {
      const user = currentUser(req);
      ok(res, await svc.listJobs(user.id, user.role));
    })
  );

  api.get(
    '/jobs/:id',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.getJobForUser(req.params.id, currentUser(req)));
    })
  );

  api.post(
    '/jobs/:id/status',
    auth,
    wrap(async (req, res) => {
      requireFields(req.body, ['status']);
      const user = currentUser(req);
      ok(res, await svc.updateJobStatus(req.params.id, user.id, user.role, req.body.status));
    })
  );

  api.post(
    '/reviews',
    auth,
    roles('homeowner'),
    wrap(async (req, res) => {
      requireFields(req.body, ['job_id']);
      ok(res, await svc.createReview(currentUser(req).id, req.body), 201);
    })
  );

  api.get(
    '/reviews/technician/:id',
    wrap(async (req, res) => {
      ok(res, await svc.listReviews(req.params.id));
    })
  );

  api.post(
    '/devices/register',
    auth,
    wrap(async (req, res) => {
      requireFields(req.body, ['token']);
      ok(res, await svc.registerDevice(currentUser(req).id, req.body.token));
    })
  );

  api.post(
    '/devices/heartbeat',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.heartbeat(currentUser(req).id));
    })
  );

  api.get(
    '/notifications',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.listNotifications(currentUser(req).id));
    })
  );

  api.post(
    '/notifications/:id/read',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.markNotificationRead(req.params.id, currentUser(req).id));
    })
  );

  api.post(
    '/messages',
    auth,
    wrap(async (req, res) => {
      requireFields(req.body, ['request_id', 'body']);
      ok(res, await svc.sendMessage(currentUser(req).id, req.body), 201);
    })
  );

  api.get(
    '/messages',
    auth,
    wrap(async (req, res) => {
      const requestId = String(req.query.request_id || '');
      if (!requestId) throw new AppError(400, 'request_id is required');
      ok(res, await svc.listMessages(currentUser(req).id, requestId));
    })
  );

  api.get(
    '/conversations',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.listConversations(currentUser(req).id));
    })
  );

  api.post(
    '/messages/:id/read',
    auth,
    wrap(async (req, res) => {
      ok(res, await svc.markMessageRead(req.params.id, currentUser(req).id));
    })
  );

  api.post(
    '/sms/inbound',
    wrap(async (req, res) => {
      const forwarded = String(req.get('x-forwarded-for') || '').split(',')[0].trim();
      const ip = forwarded || req.socket.remoteAddress || 'unknown';
      if (!(await consumeRateLimit('sms:in:' + ip, 30, 60_000))) {
        throw new AppError(429, 'Too many webhook requests');
      }
      await verifySmsWebhook(req);
      const from = req.body.From || req.body.from || req.body.sender;
      const message = req.body.Body || req.body.message || req.body.text;
      if (!from || !message) {
        ok(res, { error: 'Missing From/Body' }, 400);
        return;
      }
      await handleInboundSms(String(from), String(message));
      ok(res, { ok: true });
    })
  );

  api.get(
    '/sms/logs',
    auth,
    roles('admin'),
    wrap(async (_req, res) => {
      const { query } = require('./db');
      ok(res, await query('SELECT * FROM sms_logs ORDER BY id DESC LIMIT 100'));
    })
  );

  app.use('/api', api);
}
