import {
  Body,
  Controller,
  Delete,
  Get,
  Headers,
  HttpException,
  HttpStatus,
  Param,
  Post,
  Put,
  Query,
} from '@nestjs/common';
import { Pool } from 'pg';
import * as crypto from 'crypto';
import {
  assertAuthRateLimitAllowed,
  clearAuthRateLimit,
  constantTimeStringEqual,
  dispatchSmsOtp,
  generateNumericOtp,
  getOtpExpiryMinutes,
  hashOtp,
  hashPasswordScrypt,
  hashSessionToken,
  isDevPreviewOtpAllowed,
  isProductionEnv,
  normalizePhoneDigits,
  parsePermissionsCsv,
  phonesMatch,
  recordAuthFailure,
  requireRoles,
  signRefreshJwt,
  signSessionJwt,
  verifyBearerToken,
  verifyOtpHashConstantTime,
  verifyPasswordHash,
} from './security.util';

const pool = new Pool({ connectionString: process.env.DATABASE_URL });

function getConfiguredInitialStaffPassword(): string {
  const configured = (process.env.DEFAULT_STAFF_INITIAL_PASSWORD || '').trim();
  if (configured) return configured;
  return isProductionEnv() ? '' : 'KVWork@2026';
}

function isSuperAdminUser(row: { role?: string; is_super_admin?: boolean; employee_code?: string }): boolean {
  return (
    String(row.role || '').toUpperCase() === 'ADMIN' &&
    (Boolean(row.is_super_admin) || String(row.employee_code || '').toLowerCase() === 'admin')
  );
}

async function resolveAuthenticatedActor(authHeader?: string) {
  const payload = verifyBearerToken(authHeader);
  const { rows } = await pool.query(`SELECT * FROM employees WHERE id = $1 LIMIT 1`, [payload.sub]);
  const actor = rows[0];
  if (!actor || !actor.is_active) {
    throw new HttpException('Session revoked or account deactivated.', HttpStatus.UNAUTHORIZED);
  }
  return { payload, actor, superAdmin: isSuperAdminUser(actor) };
}

@Controller('api/v1')
export class PlatformUpgradeController {
  // =========================================================================
  // 1. SINGLE COMMON LOGIN (Auto-detects Staff, Supervisor, Admin, Super Admin)
  // =========================================================================
  @Post('auth/unified-login')
  async unifiedLogin(
    @Body() body: { identifier: string; password: string; companyCode?: string; rememberMe?: boolean },
  ) {
    const cleanId = (body.identifier || '').trim();
    const rawPassword = body.password || '';
    if (!cleanId || !rawPassword) {
      throw new HttpException('Enter your Employee ID / Login ID and password.', HttpStatus.BAD_REQUEST);
    }

    const rateKey = `unified-login:${(body.companyCode || 'ANY').trim().toUpperCase()}:${cleanId.toUpperCase()}`;
    assertAuthRateLimitAllowed(rateKey);

    const { rows } = await pool.query(
      `SELECT e.*, c.company_code, c.company_status, c.is_active AS company_active
         FROM employees e
         LEFT JOIN companies c ON c.id = e.company_id
        WHERE UPPER(e.employee_code) = UPPER($1)
        LIMIT 1`,
      [cleanId],
    );
    const user = rows[0];
    if (!user) {
      recordAuthFailure(rateKey);
      throw new HttpException('Invalid Login ID or password.', HttpStatus.UNAUTHORIZED);
    }
    if (!user.is_active) {
      throw new HttpException('This account is deactivated. Contact your administrator.', HttpStatus.FORBIDDEN);
    }

    const superAdmin = isSuperAdminUser(user);
    if (!superAdmin && user.company_id) {
      const companyActive = user.company_active !== false && String(user.company_status || 'ACTIVE') === 'ACTIVE';
      if (!companyActive) {
        throw new HttpException('Company account is inactive or suspended. Access blocked.', HttpStatus.FORBIDDEN);
      }
      if (body.companyCode && user.company_code && user.company_code.toUpperCase() !== body.companyCode.trim().toUpperCase()) {
        recordAuthFailure(rateKey);
        throw new HttpException('This account does not belong to the selected company.', HttpStatus.FORBIDDEN);
      }
    }

    const hashOk = verifyPasswordHash(rawPassword, String(user.password_hash || ''));
    const configuredInitial = getConfiguredInitialStaffPassword();
    const initialStaffOk =
      Boolean(configuredInitial) &&
      Boolean(user.initial_password_active) &&
      String(user.role).toUpperCase() === 'EMPLOYEE' &&
      constantTimeStringEqual(rawPassword, configuredInitial);

    if (!hashOk && !initialStaffOk) {
      recordAuthFailure(rateKey);
      throw new HttpException('Invalid Login ID or password.', HttpStatus.UNAUTHORIZED);
    }

    clearAuthRateLimit(rateKey);

    await pool.query(`UPDATE employees SET last_login_at = NOW() WHERE id = $1`, [user.id]);

    const assignedSite = String(user.assigned_site_name || '').trim();
    const permissions = superAdmin
      ? ['ALL']
      : user.role === 'ADMIN'
        ? parsePermissionsCsv(user.admin_permissions_csv)
        : [];

    const sessionId = crypto.randomUUID();
    const claimsPayload = {
      sub: user.id,
      role: user.role,
      code: user.employee_code,
      sid: sessionId,
      companyId: user.company_id || '',
      companyCode: user.company_code || '',
      isSuperAdmin: superAdmin,
      assignedSite,
      permissions,
    };
    const token = signSessionJwt(claimsPayload);
    const refreshToken = signRefreshJwt(claimsPayload);
    const ttlInterval = body.rememberMe === false ? '12 hours' : '30 days';
    await pool.query(
      `INSERT INTO user_sessions (id, employee_id, employee_code, role, company_id, token_hash, refresh_token_hash, device_label, expires_at)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8, NOW() + $9::interval)`,
      [
        sessionId,
        user.id,
        user.employee_code,
        user.role,
        user.company_id || null,
        hashSessionToken(token),
        hashSessionToken(refreshToken),
        'KV Workplace Unified Login',
        ttlInterval,
      ],
    );

    if (user.role === 'ADMIN') {
      await pool
        .query(
          `INSERT INTO admin_activity_logs (admin_id, admin_code, company_id, assigned_site_name, event_type, detail, actor_code)
           VALUES ($1, $2, $3, $4, 'LOGIN', $5, $2)`,
          [
            user.id,
            user.employee_code,
            user.company_id || '',
            assignedSite,
            `Authenticated as ${superAdmin ? 'Super Admin' : 'Company Admin'} (${user.company_name || 'Global'}).`,
          ],
        )
        .catch(() => undefined);
    }

    return {
      accessToken: token,
      refreshToken,
      sessionId,
      role: user.role,
      isSuperAdmin: superAdmin,
      mustChangePassword: Boolean(user.must_change_password),
      companyId: user.company_id,
      companyCode: user.company_code || '',
      companyName: user.company_name,
      assignedSiteName: assignedSite,
      permissions,
      employeeCode: user.employee_code,
      fullName: user.full_name,
    };
  }

  // =========================================================================
  // 2. FORGOT PASSWORD WITH REGISTERED MOBILE OTP VERIFICATION
  // =========================================================================
  @Post('auth/forgot-password/otp/request')
  async requestForgotPasswordOtp(@Body() body: { employeeCode: string; mobileNumber: string }) {
    const cleanCode = (body.employeeCode || '').trim().toUpperCase();
    const digits = normalizePhoneDigits(body.mobileNumber || '');
    if (!cleanCode || digits.length < 10) {
      throw new HttpException('Enter your Employee ID and registered mobile number.', HttpStatus.BAD_REQUEST);
    }

    const rateKey = `forgot-otp-req:${cleanCode}`;
    assertAuthRateLimitAllowed(rateKey, 5, 15);

    const { rows } = await pool.query(
      `SELECT * FROM employees WHERE UPPER(employee_code) = $1 LIMIT 1`,
      [cleanCode],
    );
    const user = rows[0];
    if (!user || !user.is_active || !phonesMatch(String(user.contact_number || ''), body.mobileNumber || '')) {
      recordAuthFailure(rateKey, 5, 15);
      throw new HttpException('Account details could not be verified.', HttpStatus.UNAUTHORIZED);
    }

    const recentCount = await pool.query(
      `SELECT COUNT(*)::int AS cnt FROM otp_verifications
        WHERE employee_id = $1 AND purpose = 'FORGOT_PASSWORD'
          AND created_at >= NOW() - INTERVAL '15 minutes'`,
      [user.id],
    );
    if ((recentCount.rows[0]?.cnt || 0) >= 5) {
      throw new HttpException('Too many OTP requests. Wait 15 minutes before retrying.', HttpStatus.TOO_MANY_REQUESTS);
    }

    const otp = generateNumericOtp();
    const otpHash = hashOtp(otp, digits);
    const expiryMinutes = getOtpExpiryMinutes();
    const expiresAt = new Date(Date.now() + expiryMinutes * 60_000);

    await pool.query(
      `INSERT INTO otp_verifications (employee_id, employee_code, phone_number, purpose, otp_hash, expires_at, max_attempts)
       VALUES ($1, $2, $3, 'FORGOT_PASSWORD', $4, $5, 5)`,
      [user.id, user.employee_code, digits, otpHash, expiresAt],
    );

    const sms = await dispatchSmsOtp(String(user.contact_number), otp, 'FORGOT_PASSWORD');
    return {
      success: true,
      employeeCode: user.employee_code,
      maskedMobile: `******${digits.slice(-4)}`,
      expiresInSeconds: expiryMinutes * 60,
      devPreviewOtp: !sms.delivered && isDevPreviewOtpAllowed() ? otp : undefined,
    };
  }

  @Post('auth/forgot-password/otp/verify')
  async verifyForgotPasswordOtp(
    @Body() body: { employeeCode: string; otpCode: string; newPassword: string; confirmPassword: string },
  ) {
    const cleanCode = (body.employeeCode || '').trim().toUpperCase();
    const otp = (body.otpCode || '').trim();
    if (!cleanCode || otp.length !== 6) {
      throw new HttpException('Employee ID and 6-digit OTP are required.', HttpStatus.BAD_REQUEST);
    }
    if (!body.newPassword || body.newPassword !== body.confirmPassword) {
      throw new HttpException('New password and confirmation do not match.', HttpStatus.BAD_REQUEST);
    }
    if (body.newPassword.length < 8 || !/[A-Za-z]/.test(body.newPassword) || !/\d/.test(body.newPassword)) {
      throw new HttpException('Password must be at least 8 characters with letters and digits.', HttpStatus.BAD_REQUEST);
    }
    const configuredInitial = getConfiguredInitialStaffPassword();
    if (configuredInitial && constantTimeStringEqual(body.newPassword, configuredInitial)) {
      throw new HttpException('Default onboarding password cannot be reused.', HttpStatus.BAD_REQUEST);
    }

    const rateKey = `forgot-otp-verify:${cleanCode}`;
    assertAuthRateLimitAllowed(rateKey, 5, 15);

    const { rows } = await pool.query(
      `SELECT ov.*, e.contact_number
         FROM otp_verifications ov
         JOIN employees e ON e.id = ov.employee_id
        WHERE UPPER(ov.employee_code) = $1
          AND ov.purpose = 'FORGOT_PASSWORD'
          AND ov.verified_at IS NULL
        ORDER BY ov.created_at DESC
        LIMIT 1`,
      [cleanCode],
    );
    const challenge = rows[0];
    if (!challenge) {
      recordAuthFailure(rateKey);
      throw new HttpException('No pending OTP found. Request a new OTP.', HttpStatus.UNAUTHORIZED);
    }
    if (new Date(challenge.expires_at).getTime() < Date.now()) {
      throw new HttpException('OTP has expired.', HttpStatus.UNAUTHORIZED);
    }
    if (challenge.attempts >= challenge.max_attempts) {
      throw new HttpException('Maximum OTP attempts exceeded.', HttpStatus.TOO_MANY_REQUESTS);
    }

    if (!verifyOtpHashConstantTime(otp, String(challenge.phone_number), String(challenge.otp_hash))) {
      recordAuthFailure(rateKey);
      await pool.query(`UPDATE otp_verifications SET attempts = attempts + 1 WHERE id = $1`, [challenge.id]);
      throw new HttpException('Invalid OTP code.', HttpStatus.UNAUTHORIZED);
    }

    clearAuthRateLimit(rateKey);

    const hashed = hashPasswordScrypt(body.newPassword);
    await pool.query(`UPDATE otp_verifications SET verified_at = NOW() WHERE id = $1`, [challenge.id]);
    await pool.query(
      `UPDATE employees
          SET password_hash = $1,
              must_change_password = FALSE,
              initial_password_active = FALSE,
              password_updated_at = NOW()
        WHERE id = $2`,
      [hashed, challenge.employee_id],
    );
    // Revoke all previously issued sessions after password reset
    await pool
      .query(`UPDATE user_sessions SET revoked_at = NOW() WHERE employee_id = $1 AND revoked_at IS NULL`, [
        challenge.employee_id,
      ])
      .catch(() => undefined);

    return { success: true, message: 'Password reset via OTP successfully.' };
  }

  // =========================================================================
  // 3. SUPER ADMIN — MULTI-ADMIN ACCOUNT MANAGEMENT (5+ Admins per company)
  // =========================================================================
  @Get('super-admin/company-admins')
  async listCompanyAdmins(@Headers('authorization') authHeader: string, @Query('companyId') companyId?: string) {
    const { superAdmin } = await resolveAuthenticatedActor(authHeader);
    if (!superAdmin) {
      throw new HttpException('Super Admin access required.', HttpStatus.FORBIDDEN);
    }
    const { rows } = companyId
      ? await pool.query(
          `SELECT id, employee_code, full_name, company_id, company_name,
                  COALESCE(assigned_site_name, '') AS assigned_site_name,
                  is_active, last_login_at, admin_permissions_csv, created_at
             FROM employees
            WHERE role = 'ADMIN' AND COALESCE(is_super_admin, FALSE) = FALSE AND LOWER(employee_code) <> 'admin' AND company_id = $1
            ORDER BY employee_code ASC`,
          [companyId],
        )
      : await pool.query(
          `SELECT id, employee_code, full_name, company_id, company_name,
                  COALESCE(assigned_site_name, '') AS assigned_site_name,
                  is_active, last_login_at, admin_permissions_csv, created_at
             FROM employees
            WHERE role = 'ADMIN' AND COALESCE(is_super_admin, FALSE) = FALSE AND LOWER(employee_code) <> 'admin'
            ORDER BY company_name ASC, employee_code ASC`,
        );
    return { admins: rows };
  }

  @Post('super-admin/company-admins')
  async createCompanyAdmin(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      companyId: string;
      loginId: string;
      adminName: string;
      initialPassword: string;
      contactNumber?: string;
      assignedSiteName?: string;
      permissionsCsv?: string;
    },
  ) {
    const { actor, superAdmin } = await resolveAuthenticatedActor(authHeader);
    if (!superAdmin) {
      throw new HttpException('Super Admin access required.', HttpStatus.FORBIDDEN);
    }

    const cleanLogin = (body.loginId || '').trim();
    const cleanName = (body.adminName || '').trim();
    const cleanSite = (body.assignedSiteName || '').trim();
    if (!cleanLogin || !cleanName || (body.initialPassword || '').length < 8) {
      throw new HttpException('Login ID, Admin Name, and 8+ character password are required.', HttpStatus.BAD_REQUEST);
    }
    if (cleanLogin.toLowerCase() === 'admin') {
      throw new HttpException('Reserved Super Admin Login ID cannot be reused.', HttpStatus.CONFLICT);
    }

    const compRes = await pool.query(`SELECT * FROM companies WHERE id = $1 LIMIT 1`, [body.companyId]);
    const company = compRes.rows[0];
    if (!company) {
      throw new HttpException('Selected company not found.', HttpStatus.NOT_FOUND);
    }

    const countRes = await pool.query(
      `SELECT COUNT(*)::int AS cnt FROM employees
        WHERE role = 'ADMIN' AND COALESCE(is_super_admin, FALSE) = FALSE AND LOWER(employee_code) <> 'admin' AND company_id = $1`,
      [company.id],
    );
    const maxAllowed = Number(company.max_admin_accounts || 5);
    if ((countRes.rows[0]?.cnt || 0) >= maxAllowed) {
      throw new HttpException(
        `Admin account limit reached (${maxAllowed}) for ${company.name}. Increase limit first.`,
        HttpStatus.CONFLICT,
      );
    }

    const dup = await pool.query(`SELECT id FROM employees WHERE UPPER(employee_code) = UPPER($1) LIMIT 1`, [cleanLogin]);
    if (dup.rows.length > 0) {
      throw new HttpException(`Login ID '${cleanLogin}' is already in use.`, HttpStatus.CONFLICT);
    }

    const normalizedPermissions = parsePermissionsCsv(body.permissionsCsv).join(',');
    const hashed = hashPasswordScrypt(body.initialPassword);
    const inserted = await pool.query(
      `INSERT INTO employees (
          employee_code, full_name, department, designation, role, password_hash,
          is_active, is_super_admin, company_id, company_name, assigned_site_name, contact_number, admin_permissions_csv
       ) VALUES ($1, $2, 'Administration', 'Company Administrator', 'ADMIN', $3, TRUE, FALSE, $4, $5, $6, $7, $8)
       RETURNING id, employee_code, full_name, company_id, company_name, assigned_site_name, is_active, admin_permissions_csv`,
      [
        cleanLogin,
        cleanName,
        hashed,
        company.id,
        company.name,
        cleanSite,
        (body.contactNumber || '').trim(),
        normalizedPermissions,
      ],
    );

    await pool.query(
      `INSERT INTO audit_logs (actor, action, detail) VALUES ($1, 'COMPANY_ADMIN_CREATED', $2)`,
      [
        actor.employee_code,
        `Created Company Admin ${cleanLogin} (${cleanName}) for ${company.name} [site=${cleanSite || 'ALL_SITES'}, permissions=${normalizedPermissions}]`,
      ],
    );
    await pool
      .query(
        `INSERT INTO admin_activity_logs (admin_id, admin_code, company_id, assigned_site_name, event_type, detail, actor_code)
         VALUES ($1, $2, $3, $4, 'CREATED', $5, $6)`,
        [
          inserted.rows[0].id,
          cleanLogin,
          company.id,
          cleanSite,
          `Assigned to ${company.name} (${cleanSite || 'All Sites'}) with permissions: ${normalizedPermissions}`,
          actor.employee_code,
        ],
      )
      .catch(() => undefined);

    return { admin: inserted.rows[0] };
  }

  @Put('super-admin/company-admins/:id')
  async updateCompanyAdmin(
    @Headers('authorization') authHeader: string,
    @Param('id') adminId: string,
    @Body()
    body: {
      loginId?: string;
      adminName?: string;
      companyId?: string;
      assignedSiteName?: string;
      isActive?: boolean;
      permissionsCsv?: string;
      isSuperAdmin?: boolean;
    },
  ) {
    const { actor, superAdmin } = await resolveAuthenticatedActor(authHeader);
    if (!superAdmin) {
      throw new HttpException('Super Admin access required.', HttpStatus.FORBIDDEN);
    }
    if (body.isSuperAdmin === true) {
      throw new HttpException('Promoting Company Admin to Super Admin is strictly prohibited.', HttpStatus.FORBIDDEN);
    }

    const existingRes = await pool.query(`SELECT * FROM employees WHERE id = $1 LIMIT 1`, [adminId]);
    const existing = existingRes.rows[0];
    if (!existing || existing.role !== 'ADMIN' || isSuperAdminUser(existing)) {
      throw new HttpException('Company Admin account not found or protected.', HttpStatus.NOT_FOUND);
    }

    const nextLogin = (body.loginId || existing.employee_code).trim();
    const nextName = (body.adminName || existing.full_name).trim();
    const nextCompanyId = body.companyId || existing.company_id;
    const nextSite =
      body.assignedSiteName !== undefined
        ? body.assignedSiteName.trim()
        : String(existing.assigned_site_name || '').trim();
    let nextCompanyName = existing.company_name;
    if (body.companyId && body.companyId !== existing.company_id) {
      const cRes = await pool.query(`SELECT name FROM companies WHERE id = $1 LIMIT 1`, [body.companyId]);
      if (!cRes.rows[0]) throw new HttpException('Target company not found.', HttpStatus.NOT_FOUND);
      nextCompanyName = cRes.rows[0].name;
    }

    if (nextLogin.toUpperCase() !== String(existing.employee_code).toUpperCase()) {
      const dup = await pool.query(
        `SELECT id FROM employees WHERE UPPER(employee_code) = UPPER($1) AND id <> $2 LIMIT 1`,
        [nextLogin, adminId],
      );
      if (dup.rows.length > 0) {
        throw new HttpException(`Login ID '${nextLogin}' is already in use.`, HttpStatus.CONFLICT);
      }
    }

    const nextPermissions = parsePermissionsCsv(body.permissionsCsv || existing.admin_permissions_csv || 'ALL').join(',');
    const nextActive = body.isActive ?? existing.is_active;

    const updated = await pool.query(
      `UPDATE employees
          SET employee_code = $1,
              full_name = $2,
              company_id = $3,
              company_name = $4,
              assigned_site_name = $5,
              is_active = $6,
              admin_permissions_csv = $7
        WHERE id = $8
       RETURNING id, employee_code, full_name, company_id, company_name, assigned_site_name, is_active, last_login_at, admin_permissions_csv`,
      [nextLogin, nextName, nextCompanyId, nextCompanyName, nextSite, nextActive, nextPermissions, adminId],
    );

    if (!nextActive) {
      await pool
        .query(`UPDATE user_sessions SET revoked_at = NOW() WHERE employee_id = $1 AND revoked_at IS NULL`, [adminId])
        .catch(() => undefined);
    }

    await pool.query(
      `INSERT INTO audit_logs (actor, action, detail) VALUES ($1, 'COMPANY_ADMIN_UPDATED', $2)`,
      [
        actor.employee_code,
        `Updated Company Admin ${existing.employee_code} -> ${nextLogin} (${nextName}), company=${nextCompanyName}, site=${nextSite || 'ALL_SITES'}, active=${nextActive}`,
      ],
    );
    await pool
      .query(
        `INSERT INTO admin_activity_logs (admin_id, admin_code, company_id, assigned_site_name, event_type, detail, actor_code)
         VALUES ($1, $2, $3, $4, $5, $6, $7)`,
        [
          adminId,
          nextLogin,
          nextCompanyId,
          nextSite,
          nextActive ? 'UPDATED' : 'SUSPENDED',
          `Permissions=${nextPermissions}, site=${nextSite || 'All Sites'}, active=${nextActive}`,
          actor.employee_code,
        ],
      )
      .catch(() => undefined);
    return { admin: updated.rows[0] };
  }

  @Delete('super-admin/company-admins/:id')
  async removeCompanyAdmin(
    @Headers('authorization') authHeader: string,
    @Param('id') adminId: string,
  ) {
    const { actor, superAdmin } = await resolveAuthenticatedActor(authHeader);
    if (!superAdmin) {
      throw new HttpException('Super Admin access required.', HttpStatus.FORBIDDEN);
    }
    const existingRes = await pool.query(`SELECT * FROM employees WHERE id = $1 LIMIT 1`, [adminId]);
    const existing = existingRes.rows[0];
    if (!existing || existing.role !== 'ADMIN' || isSuperAdminUser(existing)) {
      throw new HttpException('Company Admin account not found or protected.', HttpStatus.NOT_FOUND);
    }
    await pool.query(`DELETE FROM user_sessions WHERE employee_id = $1`, [adminId]).catch(() => undefined);
    await pool.query(`DELETE FROM employees WHERE id = $1 AND COALESCE(is_super_admin, FALSE) = FALSE`, [adminId]);
    await pool.query(
      `INSERT INTO audit_logs (actor, action, detail) VALUES ($1, 'COMPANY_ADMIN_REMOVED', $2)`,
      [actor.employee_code, `Removed Company Admin ${existing.employee_code} (${existing.full_name}) from ${existing.company_name}`],
    );
    await pool
      .query(
        `INSERT INTO admin_activity_logs (admin_id, admin_code, company_id, assigned_site_name, event_type, detail, actor_code)
         VALUES ($1, $2, $3, $4, 'REMOVED', $5, $6)`,
        [
          adminId,
          existing.employee_code,
          existing.company_id || '',
          String(existing.assigned_site_name || ''),
          `Removed by Super Admin ${actor.employee_code}`,
          actor.employee_code,
        ],
      )
      .catch(() => undefined);
    return { removed: true, id: adminId };
  }

  @Get('super-admin/company-admins/:id/activity')
  async getCompanyAdminActivity(
    @Headers('authorization') authHeader: string,
    @Param('id') adminId: string,
  ) {
    const { superAdmin } = await resolveAuthenticatedActor(authHeader);
    if (!superAdmin) {
      throw new HttpException('Super Admin access required.', HttpStatus.FORBIDDEN);
    }
    const { rows } = await pool.query(
      `SELECT id, admin_id, admin_code, company_id, assigned_site_name, event_type, detail, actor_code, created_at
         FROM admin_activity_logs
        WHERE admin_id = $1
        ORDER BY created_at DESC
        LIMIT 50`,
      [adminId],
    );
    return { activity: rows };
  }

  @Post('super-admin/company-admins/:id/reset-password')
  async resetCompanyAdminPassword(
    @Headers('authorization') authHeader: string,
    @Param('id') adminId: string,
    @Body() body: { newPassword: string; requireChangeOnNextLogin?: boolean },
  ) {
    const { actor, superAdmin } = await resolveAuthenticatedActor(authHeader);
    if (!superAdmin) {
      throw new HttpException('Super Admin access required.', HttpStatus.FORBIDDEN);
    }
    if (!body.newPassword || body.newPassword.length < 8) {
      throw new HttpException('New password must be at least 8 characters.', HttpStatus.BAD_REQUEST);
    }
    const existingRes = await pool.query(`SELECT * FROM employees WHERE id = $1 LIMIT 1`, [adminId]);
    const existing = existingRes.rows[0];
    if (!existing || existing.role !== 'ADMIN' || isSuperAdminUser(existing)) {
      throw new HttpException('Company Admin account not found or protected.', HttpStatus.NOT_FOUND);
    }

    await pool.query(
      `UPDATE employees
          SET password_hash = $1,
              must_change_password = $2,
              password_updated_at = NOW()
        WHERE id = $3`,
      [hashPasswordScrypt(body.newPassword), Boolean(body.requireChangeOnNextLogin), adminId],
    );
    await pool
      .query(`UPDATE user_sessions SET revoked_at = NOW() WHERE employee_id = $1 AND revoked_at IS NULL`, [adminId])
      .catch(() => undefined);
    await pool.query(
      `INSERT INTO audit_logs (actor, action, detail) VALUES ($1, 'COMPANY_ADMIN_PASSWORD_RESET', $2)`,
      [actor.employee_code, `Reset password for Company Admin ${existing.employee_code}`],
    );
    return { success: true };
  }

  @Put('super-admin/companies/:id/admin-limit')
  async updateCompanyAdminLimit(
    @Headers('authorization') authHeader: string,
    @Param('id') companyId: string,
    @Body() body: { maxAdminAccounts: number },
  ) {
    const { actor, superAdmin } = await resolveAuthenticatedActor(authHeader);
    if (!superAdmin) {
      throw new HttpException('Super Admin access required.', HttpStatus.FORBIDDEN);
    }
    const limit = Number(body.maxAdminAccounts);
    if (!Number.isInteger(limit) || limit < 1 || limit > 100) {
      throw new HttpException('Admin limit must be between 1 and 100.', HttpStatus.BAD_REQUEST);
    }
    await pool.query(`UPDATE companies SET max_admin_accounts = $1 WHERE id = $2`, [limit, companyId]);
    await pool.query(
      `INSERT INTO audit_logs (actor, action, detail) VALUES ($1, 'COMPANY_ADMIN_LIMIT_UPDATED', $2)`,
      [actor.employee_code, `Set max_admin_accounts=${limit} for company ${companyId}`],
    );
    return { success: true, maxAdminAccounts: limit };
  }

  // =========================================================================
  // 4. DUTY HOURS PHONE RESTRICTIONS POLICY & REMOTE EMERGENCY UNLOCK
  // =========================================================================
  @Get('duty-restrictions/policy')
  async getDutyRestrictionPolicy(@Headers('authorization') authHeader: string) {
    await resolveAuthenticatedActor(authHeader);
    const { rows } = await pool.query(`SELECT * FROM duty_restriction_policies WHERE id = 'default' LIMIT 1`);
    return { policy: rows[0] || null };
  }

  @Put('duty-restrictions/policy')
  async updateDutyRestrictionPolicy(
    @Headers('authorization') authHeader: string,
    @Body() body: Record<string, unknown>,
  ) {
    const { payload, actor, superAdmin } = await resolveAuthenticatedActor(authHeader);
    requireRoles(payload, ['ADMIN']);
    if (!superAdmin) {
      throw new HttpException(
        'Forbidden: global platform duty restriction policy can only be edited by Super Admin.',
        HttpStatus.FORBIDDEN,
      );
    }
    const shiftMinutes = Math.min(1440, Math.max(30, Number(body.shiftDurationMinutes ?? 540)));
    const { rows } = await pool.query(
      `UPDATE duty_restriction_policies
          SET restrictions_enabled = COALESCE($1, restrictions_enabled),
              shift_duration_minutes = $2,
              release_on_festival_mode = COALESCE($3, release_on_festival_mode),
              allow_mobile_data_control = COALESCE($4, allow_mobile_data_control),
              allow_bluetooth_control = COALESCE($5, allow_bluetooth_control),
              allow_airplane_mode_control = COALESCE($6, allow_airplane_mode_control),
              allow_sound_mode_control = COALESCE($7, allow_sound_mode_control),
              allow_volume_control = COALESCE($8, allow_volume_control),
              block_notification_shade = COALESCE($9, block_notification_shade),
              block_settings_app = COALESCE($10, block_settings_app),
              block_recent_apps = COALESCE($11, block_recent_apps),
              block_clock_tampering = COALESCE($12, block_clock_tampering),
              updated_by_code = $13,
              updated_at = NOW()
        WHERE id = 'default'
       RETURNING *`,
      [
        body.restrictionsEnabled,
        shiftMinutes,
        body.releaseOnFestivalMode,
        body.allowMobileDataControl,
        body.allowBluetoothControl,
        body.allowAirplaneModeControl,
        body.allowSoundModeControl,
        body.allowVolumeControl,
        body.blockNotificationShade,
        body.blockSettingsApp,
        body.blockRecentApps,
        body.blockClockTampering,
        actor.employee_code,
      ],
    );
    return { policy: rows[0] };
  }

  @Post('duty-restrictions/remote-unlock')
  async remoteEmergencyUnlock(
    @Headers('authorization') authHeader: string,
    @Body() body: { employeeId: string; reason?: string },
  ) {
    const { payload, actor, superAdmin } = await resolveAuthenticatedActor(authHeader);
    requireRoles(payload, ['ADMIN']);

    const targetRes = await pool.query(`SELECT * FROM employees WHERE id = $1 LIMIT 1`, [body.employeeId]);
    const target = targetRes.rows[0];
    if (!target) {
      throw new HttpException('Staff account not found.', HttpStatus.NOT_FOUND);
    }
    if (!superAdmin && target.company_id !== actor.company_id) {
      throw new HttpException('Cross-company remote unlock denied.', HttpStatus.FORBIDDEN);
    }

    await pool.query(
      `UPDATE attendance_sessions
          SET emergency_unlocked = TRUE
        WHERE employee_id = $1 AND clock_out_at IS NULL`,
      [target.id],
    );
    await pool.query(
      `INSERT INTO audit_logs (actor, action, detail) VALUES ($1, 'REMOTE_EMERGENCY_UNLOCK', $2)`,
      [actor.employee_code, `Remote emergency unlock for ${target.employee_code}: ${(body.reason || 'Admin authorized').trim()}`],
    );
    return { success: true };
  }

  // =========================================================================
  // 5. DUTY-HOURS APPLICATION-WISE BATTERY CONSUMPTION MONITORING
  // =========================================================================
  @Post('battery/telemetry')
  async ingestBatteryTelemetry(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      records: Array<{
        packageName: string;
        appName: string;
        appCategory?: string;
        isUnauthorizedApp?: boolean;
        batteryPercent?: number | null;
        estimatedMah?: number | null;
        attributionStatus?: string;
        foregroundMinutes?: number;
        backgroundMinutes?: number;
        monitoringStartAt: string;
        monitoringEndAt: string;
        deviceModel?: string;
        androidVersion?: string;
        enforcementCapability?: string;
      }>;
    },
  ) {
    const { actor } = await resolveAuthenticatedActor(authHeader);
    const items = Array.isArray(body.records) ? body.records : [];
    const todayKey = new Date().toISOString().slice(0, 10);

    for (const rec of items) {
      const hasRealBattery = rec.batteryPercent != null || rec.estimatedMah != null;
      const safeStatus = hasRealBattery ? rec.attributionStatus || 'REPORTED' : 'DATA_UNAVAILABLE';
      await pool.query(
        `INSERT INTO battery_usage_records (
            company_id, company_name, employee_id, employee_code, employee_name,
            building_name, floor_name, date_key, package_name, app_name, app_category,
            is_unauthorized_app, battery_percent, estimated_mah, attribution_status,
            foreground_minutes, background_minutes, monitoring_start_at, monitoring_end_at,
            device_model, android_version, enforcement_capability
         ) VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16,$17,$18,$19,$20,$21,$22)`,
        [
          actor.company_id || '',
          actor.company_name || '',
          actor.id,
          actor.employee_code,
          actor.full_name,
          actor.building_name || '',
          actor.assigned_floor_name || '',
          todayKey,
          rec.packageName,
          rec.appName,
          rec.appCategory || 'Other Installed App',
          Boolean(rec.isUnauthorizedApp),
          safeStatus === 'REPORTED' ? rec.batteryPercent ?? null : null,
          safeStatus === 'REPORTED' ? rec.estimatedMah ?? null : null,
          safeStatus,
          Number(rec.foregroundMinutes || 0),
          Number(rec.backgroundMinutes || 0),
          rec.monitoringStartAt,
          rec.monitoringEndAt,
          rec.deviceModel || '',
          rec.androidVersion || '',
          rec.enforcementCapability || 'PERSONAL_BYOD',
        ],
      );
    }

    return { success: true, ingestedCount: items.length };
  }

  @Get('battery/dashboard')
  async getBatteryDashboard(
    @Headers('authorization') authHeader: string,
    @Query('companyId') companyId?: string,
  ) {
    const { payload, actor, superAdmin } = await resolveAuthenticatedActor(authHeader);
    requireRoles(payload, ['ADMIN', 'SUPERVISOR']);

    const scopedCompanyId = superAdmin ? companyId || null : actor.company_id;
    const recordsRes = scopedCompanyId
      ? await pool.query(
          `SELECT * FROM battery_usage_records WHERE company_id = $1 ORDER BY recorded_at DESC LIMIT 500`,
          [scopedCompanyId],
        )
      : await pool.query(`SELECT * FROM battery_usage_records ORDER BY recorded_at DESC LIMIT 500`);

    const alertsRes = scopedCompanyId
      ? await pool.query(
          `SELECT * FROM battery_alerts WHERE company_id = $1 ORDER BY created_at DESC LIMIT 200`,
          [scopedCompanyId],
        )
      : await pool.query(`SELECT * FROM battery_alerts ORDER BY created_at DESC LIMIT 200`);

    return {
      scope: scopedCompanyId || 'ALL_COMPANIES',
      records: recordsRes.rows,
      alerts: alertsRes.rows,
    };
  }
}
