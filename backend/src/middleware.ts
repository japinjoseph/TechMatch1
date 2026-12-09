import { NextFunction, Request, Response } from 'express';
import { AppError, verifyToken } from './utils';
import { AuthUser, Role } from './types';

export function auth(req: Request, _res: Response, next: NextFunction) {
  const header = req.headers.authorization || '';
  const token = header.replace(/^Bearer\s+/i, '').trim();
  if (!token) return next(new AppError(401, 'Please log in'));
  (req as any).user = verifyToken(token);
  next();
}

export function roles(...allowed: Role[]) {
  return (req: Request, _res: Response, next: NextFunction) => {
    const user = (req as any).user as AuthUser;
    if (!user || !allowed.includes(user.role)) {
      return next(new AppError(403, 'Not allowed for this account type'));
    }
    next();
  };
}

export function currentUser(req: Request): AuthUser {
  return (req as any).user as AuthUser;
}
