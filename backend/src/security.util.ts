import * as crypto from 'crypto';
import * as fs from 'fs';
import * as path from 'path';
import * as jwt from 'jsonwebtoken';
import { HttpException, HttpStatus } from '@nestjs/common';

const EPHEMERAL_FALLBACK_JWT_SECRET = crypto.randomBytes(32).toString('hex');
const LEGACY_SALT = 'OfficeOS::BYOD::2026::EnterpriseSalt';

export function getJwtSecret(): string {
  const fromEnv = process.env.JWT_SECRET?.trim();
  return fromEnv && fromEnv.length >= 16 ? fromEnv : EPHEMERAL_FALLBACK_JWT_SECRET;
}

export function getOtpExpiryMinutes(): number {
  const parsed = Number(process.env.OTP_EXPIRY_MINUTES || '5');
  return Number.isFinite(parsed) && parsed >= 1 && parsed <= 30 ? parsed : 5;
}

/**
 * Hashes passwords with scrypt + unique random 16-byte salt (recommended production hashing).
 * Format: scrypt$<saltHex>$<derivedHex>
 */
export function hashPasswordScrypt(rawPassword: string): string {
  const salt = crypto.randomBytes(16).toString('hex');
  const derived = crypto.scryptSync(rawPassword, salt, 64).toString('hex');
  return `scrypt$${salt}$${derived}`;
}

/**
 * Verifies password against either scrypt$<salt>$<hash> or legacy SHA-256 seeded hash.
 */
export function verifyPasswordHash(rawPassword: string, storedHash: string): boolean {
  if (!rawPassword || !storedHash) return false;
  if (storedHash.startsWith('scrypt$')) {
    const parts = storedHash.split('$');
    if (parts.length !== 3) return false;
    const [, salt, expectedHex] = parts;
    const derived = crypto.scryptSync(rawPassword, salt, 64);
    const expected = Buffer.from(expectedHex, 'hex');
    if (derived.length !== expected.length) return false;
    return crypto.timingSafeEqual(derived, expected);
  }
  const legacy = crypto
    .createHash('sha256')
    .update(`${LEGACY_SALT}::${rawPassword}`)
    .digest('hex');
  const a = Buffer.from(legacy, 'utf8');
  const b = Buffer.from(storedHash, 'utf8');
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

export function normalizePhoneDigits(raw: string): string {
  return (raw || '').replace(/\D/g, '');
}

export function phonesMatch(a: string, b: string): boolean {
  const da = normalizePhoneDigits(a);
  const db = normalizePhoneDigits(b);
  if (da.length < 7 || db.length < 7) return false;
  if (da === db) return true;
  // Match last 10 digits when country codes differ (e.g., +91 9876543210 vs 9876543210)
  return da.slice(-10) === db.slice(-10);
}

export function generateNumericOtp(): string {
  return String(crypto.randomInt(100000, 1000000));
}

export function hashOtp(otp: string, phoneDigits: string): string {
  return crypto
    .createHmac('sha256', getJwtSecret())
    .update(`${phoneDigits}::${otp}`)
    .digest('hex');
}

export function hashSessionToken(token: string): string {
  return crypto.createHash('sha256').update(token).digest('hex');
}

export const ADMIN_PERMISSION_KEYS = [
  'ALL',
  'STAFF_MANAGE',
  'MASTER_EXCEL_MANAGE',
  'FLOORS_MANAGE',
  'SHIFTS_MANAGE',
  'FESTIVAL_THEME_MANAGE',
  'SUPERVISOR_MANAGE',
  'REPORTS_VIEW',
  'AUDIT_VIEW',
] as const;

export function parsePermissionsCsv(csv?: string | null): string[] {
  const tokens = String(csv || 'ALL')
    .split(',')
    .map((p) => p.trim().toUpperCase())
    .filter(Boolean);
  return tokens.length > 0 ? Array.from(new Set(tokens)) : ['ALL'];
}

export interface SessionClaims {
  sub: string;
  role: string;
  code: string;
  sid?: string;
  companyId?: string;
  companyCode?: string;
  isSuperAdmin?: boolean;
  assignedSite?: string;
  permissions?: string[];
}

export function signSessionJwt(claims: SessionClaims): string {
  return jwt.sign(claims, getJwtSecret(), { expiresIn: '24h' });
}

export function verifyBearerToken(authHeader?: string): SessionClaims {
  if (!authHeader?.startsWith('Bearer ')) {
    throw new HttpException('Authentication required.', HttpStatus.UNAUTHORIZED);
  }
  const token = authHeader.slice(7).trim();
  try {
    return jwt.verify(token, getJwtSecret()) as SessionClaims;
  } catch {
    throw new HttpException('Invalid or expired session token.', HttpStatus.UNAUTHORIZED);
  }
}

export function requireRoles(claims: SessionClaims, allowedRoles: string[]): void {
  if (!allowedRoles.includes(claims.role)) {
    throw new HttpException(
      `Forbidden: requires role ${allowedRoles.join(' or ')}.`,
      HttpStatus.FORBIDDEN,
    );
  }
}

export function requireSuperAdminClaim(claims: SessionClaims): void {
  if (claims.role !== 'ADMIN' || !claims.isSuperAdmin) {
    throw new HttpException(
      'Forbidden: Super Admin access is required for global platform management.',
      HttpStatus.FORBIDDEN,
    );
  }
}

export function assertTenantScope(
  claims: SessionClaims,
  targetCompanyId?: string | null,
): string {
  if (!claims.companyId && !claims.isSuperAdmin) {
    throw new HttpException('Tenant company binding missing in session.', HttpStatus.FORBIDDEN);
  }
  if (targetCompanyId && !claims.isSuperAdmin && claims.companyId !== targetCompanyId) {
    throw new HttpException(
      'Forbidden: cross-company data access is strictly prohibited.',
      HttpStatus.FORBIDDEN,
    );
  }
  return targetCompanyId || claims.companyId || '';
}

export function assertSiteScope(
  claims: SessionClaims,
  targetSite?: string | null,
): void {
  if (claims.isSuperAdmin) return;
  const boundSite = (claims.assignedSite || '').trim();
  const requestedSite = (targetSite || '').trim();
  if (boundSite && requestedSite && boundSite.toLowerCase() !== requestedSite.toLowerCase()) {
    throw new HttpException(
      `Forbidden: account is restricted to assigned site '${boundSite}'.`,
      HttpStatus.FORBIDDEN,
    );
  }
}

export function assertPermission(
  claims: SessionClaims,
  requiredPermission?: string | null,
): void {
  if (!requiredPermission) return;
  if (claims.isSuperAdmin) return;
  if (claims.role !== 'ADMIN') return;
  const granted = (claims.permissions && claims.permissions.length > 0
    ? claims.permissions
    : ['ALL']
  ).map((p) => p.toUpperCase());
  const normalized = requiredPermission.trim().toUpperCase();
  if (!granted.includes('ALL') && !granted.includes(normalized)) {
    throw new HttpException(
      `Forbidden: Admin account lacks required permission '${normalized}'.`,
      HttpStatus.FORBIDDEN,
    );
  }
}

/**
 * Unified 5-point server-side access control validator (Section 8):
 * 1. User authentication (already verified via verifyBearerToken)
 * 2. Company ID tenant isolation
 * 3. Assigned site / location confinement
 * 4. User role verification
 * 5. Specific operation permission enforcement
 */
export function assertFivePointAccess(
  claims: SessionClaims,
  options: {
    allowedRoles: string[];
    targetCompanyId?: string | null;
    targetSite?: string | null;
    requiredPermission?: string | null;
  },
): string {
  requireRoles(claims, options.allowedRoles);
  const scopedCompanyId = assertTenantScope(claims, options.targetCompanyId);
  assertSiteScope(claims, options.targetSite);
  assertPermission(claims, options.requiredPermission);
  return scopedCompanyId;
}

/**
 * Dispatches OTP SMS via configured external provider (Twilio or HTTPS SMS Webhook).
 * Never hardcodes credentials; reads strictly from process.env.
 */
export async function dispatchSmsOtp(
  phoneNumber: string,
  otpCode: string,
  purpose: 'LOGIN' | 'APP_LOGOUT',
): Promise<{ delivered: boolean; channel: string }> {
  const message =
    purpose === 'APP_LOGOUT'
      ? `KV Workplace App Logout verification OTP: ${otpCode}. Expires in ${getOtpExpiryMinutes()} min.`
      : `KV Workplace Login OTP: ${otpCode}. Expires in ${getOtpExpiryMinutes()} min.`;

  const twilioSid = process.env.TWILIO_ACCOUNT_SID?.trim();
  const twilioToken = process.env.TWILIO_AUTH_TOKEN?.trim();
  const twilioFrom = process.env.TWILIO_FROM_NUMBER?.trim();

  if (twilioSid && twilioToken && twilioFrom) {
    try {
      const auth = Buffer.from(`${twilioSid}:${twilioToken}`).toString('base64');
      const form = new URLSearchParams({
        To: phoneNumber,
        From: twilioFrom,
        Body: message,
      });
      const res = await fetch(
        `https://api.twilio.com/2010-04-01/Accounts/${encodeURIComponent(twilioSid)}/Messages.json`,
        {
          method: 'POST',
          headers: {
            Authorization: `Basic ${auth}`,
            'Content-Type': 'application/x-www-form-urlencoded',
          },
          body: form.toString(),
        },
      );
      if (res.ok) return { delivered: true, channel: 'TWILIO_SMS' };
    } catch {
      // Fall through to gateway status
    }
  }

  const webhookUrl = process.env.SMS_WEBHOOK_URL?.trim();
  if (webhookUrl && (webhookUrl.startsWith('https://') || webhookUrl.startsWith('http://'))) {
    try {
      const res = await fetch(webhookUrl, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          ...(process.env.SMS_WEBHOOK_TOKEN
            ? { Authorization: `Bearer ${process.env.SMS_WEBHOOK_TOKEN}` }
            : {}),
        },
        body: JSON.stringify({ to: phoneNumber, message, purpose }),
      });
      if (res.ok) return { delivered: true, channel: 'SMS_WEBHOOK' };
    } catch {
      // Fall through
    }
  }

  return { delivered: false, channel: 'DEV_PREVIEW_CONSOLE' };
}

/**
 * Dispatches real FCM Push Notification with sound when FCM_SERVER_KEY is configured.
 */
export async function dispatchFcmPush(
  tokens: string[],
  title: string,
  body: string,
  data: Record<string, string>,
): Promise<{ sentCount: number; invalidTokens: string[] }> {
  const fcmKey = process.env.FCM_SERVER_KEY?.trim();
  if (!fcmKey || tokens.length === 0) {
    return { sentCount: 0, invalidTokens: [] };
  }

  const invalidTokens: string[] = [];
  let sentCount = 0;

  try {
    const res = await fetch('https://fcm.googleapis.com/fcm/send', {
      method: 'POST',
      headers: {
        Authorization: `key=${fcmKey}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        registration_ids: tokens,
        priority: 'high',
        notification: {
          title,
          body,
          sound: 'default',
          android_channel_id: 'kv_complaint_alerts_sound',
        },
        data,
      }),
    });
    if (res.ok) {
      const json = (await res.json()) as {
        success?: number;
        results?: Array<{ error?: string }>;
      };
      sentCount = json.success || 0;
      (json.results || []).forEach((r, idx) => {
        if (r.error === 'NotRegistered' || r.error === 'InvalidRegistration') {
          invalidTokens.push(tokens[idx]);
        }
      });
    }
  } catch {
    // Non-fatal: notification still persisted in DB for polling/in-app delivery
  }

  return { sentCount, invalidTokens };
}

/**
 * Validates and writes a base64-encoded JPEG/PNG/WebP image safely inside UPLOAD_DIR
 * with strict path confinement and magic-byte verification.
 */
export function saveValidatedBase64Photo(
  base64Data: string,
  prefix: 'report' | 'completion' | 'logo',
): { fileName: string; relativeUrl: string; absolutePath: string; mimeType: string; byteSize: number } {
  const cleaned = (base64Data || '').replace(/^data:image\/[a-zA-Z0-9+.-]+;base64,/, '').trim();
  if (!cleaned) {
    throw new HttpException('Photo payload is empty.', HttpStatus.BAD_REQUEST);
  }
  const buffer = Buffer.from(cleaned, 'base64');
  if (buffer.length < 16 || buffer.length > 8 * 1024 * 1024) {
    throw new HttpException('Photo file must be between 16 bytes and 8 MB.', HttpStatus.BAD_REQUEST);
  }

  // Verify real image magic bytes (JPEG, PNG, or WebP)
  const isJpeg = buffer[0] === 0xff && buffer[1] === 0xd8 && buffer[2] === 0xff;
  const isPng =
    buffer[0] === 0x89 && buffer[1] === 0x50 && buffer[2] === 0x4e && buffer[3] === 0x47;
  const isWebp =
    buffer.subarray(0, 4).toString('ascii') === 'RIFF' &&
    buffer.subarray(8, 12).toString('ascii') === 'WEBP';

  if (!isJpeg && !isPng && !isWebp) {
    throw new HttpException('Unsupported photo format. Upload JPEG, PNG, or WebP.', HttpStatus.BAD_REQUEST);
  }

  const ext = isJpeg ? 'jpg' : isPng ? 'png' : 'webp';
  const mimeType = isJpeg ? 'image/jpeg' : isPng ? 'image/png' : 'image/webp';
  const uploadDir = path.resolve(process.env.UPLOAD_DIR || path.join(process.cwd(), 'uploads'));
  fs.mkdirSync(uploadDir, { recursive: true });

  const fileName = `${prefix}_${Date.now()}_${crypto.randomUUID().slice(0, 8)}.${ext}`;
  const absolutePath = path.resolve(uploadDir, fileName);
  if (!absolutePath.startsWith(uploadDir + path.sep)) {
    throw new HttpException('Invalid upload path.', HttpStatus.BAD_REQUEST);
  }

  fs.writeFileSync(absolutePath, buffer);
  return {
    fileName,
    relativeUrl: `/api/v1/uploads/${fileName}`,
    absolutePath,
    mimeType,
    byteSize: buffer.length,
  };
}

export function resolveConfinedUploadPath(fileName: string): string {
  const safeBase = path.basename(fileName || '');
  if (!safeBase || safeBase !== fileName) {
    throw new HttpException('Invalid file name.', HttpStatus.BAD_REQUEST);
  }
  const uploadDir = path.resolve(process.env.UPLOAD_DIR || path.join(process.cwd(), 'uploads'));
  const resolved = path.resolve(uploadDir, safeBase);
  if (!resolved.startsWith(uploadDir + path.sep)) {
    throw new HttpException('Forbidden path.', HttpStatus.FORBIDDEN);
  }
  return resolved;
}
