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
} from '@nestjs/common';
import { Pool } from 'pg';
import * as crypto from 'crypto';
import {
  assertAuthRateLimitAllowed,
  clearAuthRateLimit,
  dispatchFcmPush,
  dispatchSmsOtp,
  generateNumericOtp,
  getOtpExpiryMinutes,
  hashOtp,
  hashPasswordScrypt,
  hashSessionToken,
  isDevPreviewOtpAllowed,
  normalizePhoneDigits,
  parsePermissionsCsv,
  phonesMatch,
  recordAuthFailure,
  requireRoles,
  revokeSessionInMemory,
  signRefreshJwt,
  signSessionJwt,
  verifyBearerToken,
  verifyOtpHashConstantTime,
  verifyPasswordHash,
  verifyRefreshToken,
} from './security.util';

const pool = new Pool({ connectionString: process.env.DATABASE_URL });
const NINE_HOURS_MS = 9 * 60 * 60 * 1000;

@Controller('api/v1')
export class AuthAndShiftController {
  @Get('time')
  async serverTime() {
    const res = await pool.query('SELECT NOW() AS server_now');
    const serverNow = new Date(res.rows[0].server_now);
    return {
      serverTimestampMs: serverNow.getTime(),
      serverIsoUtc: serverNow.toISOString(),
    };
  }

  // ============================================================
  // PART 1.1: SUPERVISOR / STAFF OTP LOGIN (Admin-provided Emp ID + Mobile Number)
  // ============================================================
  @Post('auth/otp/request')
  async requestLoginOtp(
    @Body() body: { employeeCode?: string; phoneNumber: string },
  ) {
    const cleanPhone = (body.phoneNumber || '').trim();
    const digits = normalizePhoneDigits(cleanPhone);
    if (digits.length < 10 || digits.length > 15) {
      throw new HttpException('Enter a valid registered mobile phone number.', HttpStatus.BAD_REQUEST);
    }

    const empCode = (body.employeeCode || '').trim();
    const { rows } = empCode
      ? await pool.query(
          `SELECT * FROM employees WHERE UPPER(employee_code) = UPPER($1) AND role IN ('EMPLOYEE', 'SUPERVISOR') LIMIT 1`,
          [empCode],
        )
      : await pool.query(
          `SELECT * FROM employees WHERE role IN ('EMPLOYEE', 'SUPERVISOR') ORDER BY created_at ASC`,
        );

    const user = rows.find((r) => phonesMatch(String(r.contact_number || ''), cleanPhone));
    if (!user) {
      throw new HttpException(
        'Mobile number or Employee ID does not match an Admin-registered active account.',
        HttpStatus.UNAUTHORIZED,
      );
    }
    if (!user.is_active) {
      throw new HttpException(
        'Account is deactivated by administrator. Login denied.',
        HttpStatus.FORBIDDEN,
      );
    }

    // Enforce resend rate limit: max 5 OTP requests within 15 minutes
    const recentRes = await pool.query(
      `SELECT COUNT(*)::int AS cnt FROM otp_verifications
        WHERE employee_id = $1 AND purpose = 'LOGIN' AND created_at > NOW() - INTERVAL '15 minutes'`,
      [user.id],
    );
    if ((recentRes.rows[0]?.cnt || 0) >= 5) {
      throw new HttpException(
        'Too many OTP requests. Please wait before requesting a new OTP.',
        HttpStatus.TOO_MANY_REQUESTS,
      );
    }

    const otp = generateNumericOtp();
    const otpHash = hashOtp(otp, digits);
    const expiryMinutes = getOtpExpiryMinutes();
    const expiresAt = new Date(Date.now() + expiryMinutes * 60_000);

    await pool.query(
      `INSERT INTO otp_verifications (employee_id, employee_code, phone_number, purpose, otp_hash, expires_at, max_attempts)
       VALUES ($1, $2, $3, 'LOGIN', $4, $5, 5)`,
      [user.id, user.employee_code, digits, otpHash, expiresAt],
    );

    const smsStatus = await dispatchSmsOtp(user.contact_number, otp, 'LOGIN');
    return {
      success: true,
      employeeCode: user.employee_code,
      fullName: user.fullName || user.full_name,
      role: user.role,
      expiresInSeconds: expiryMinutes * 60,
      deliveryChannel: smsStatus.channel,
      // Only expose OTP preview in non-production dev/testing when external SMS provider is unconfigured
      devPreviewOtp: !smsStatus.delivered && isDevPreviewOtpAllowed() ? otp : undefined,
    };
  }

  @Post('auth/otp/verify')
  async verifyLoginOtp(
    @Body() body: { employeeCode?: string; phoneNumber: string; otp: string; deviceLabel?: string },
  ) {
    const digits = normalizePhoneDigits(body.phoneNumber || '');
    const otpCode = (body.otp || '').trim();
    if (digits.length < 10 || otpCode.length !== 6) {
      throw new HttpException('Valid mobile number and 6-digit OTP are required.', HttpStatus.BAD_REQUEST);
    }

    const otpRes = await pool.query(
      `SELECT ov.*, e.is_active, e.role, e.full_name, e.company_id, e.company_name,
              COALESCE(e.assigned_site_name, '') AS assigned_site_name,
              e.assigned_floor_name, e.assigned_area_name, e.contact_number
         FROM otp_verifications ov
         JOIN employees e ON e.id = ov.employee_id
        WHERE ov.phone_number = $1
          AND ov.purpose = 'LOGIN'
          AND ov.verified_at IS NULL
        ORDER BY ov.created_at DESC
        LIMIT 1`,
      [digits],
    );
    const challenge = otpRes.rows[0];
    if (!challenge) {
      throw new HttpException('No pending OTP challenge found. Request a new OTP.', HttpStatus.UNAUTHORIZED);
    }
    if (!challenge.is_active) {
      throw new HttpException('Account is inactive.', HttpStatus.FORBIDDEN);
    }
    if (body.employeeCode && challenge.employee_code.toUpperCase() !== body.employeeCode.trim().toUpperCase()) {
      throw new HttpException('Employee ID does not match the OTP request.', HttpStatus.UNAUTHORIZED);
    }
    if (new Date(challenge.expires_at).getTime() < Date.now()) {
      throw new HttpException('OTP has expired. Request a new OTP.', HttpStatus.UNAUTHORIZED);
    }
    if (challenge.attempts >= challenge.max_attempts) {
      throw new HttpException('Maximum OTP verification attempts exceeded.', HttpStatus.TOO_MANY_REQUESTS);
    }

    const rlKey = `otp-verify:${digits}`;
    assertAuthRateLimitAllowed(rlKey, 5, 15);
    if (!verifyOtpHashConstantTime(otpCode, digits, String(challenge.otp_hash || ''))) {
      recordAuthFailure(rlKey, 5, 15);
      await pool.query(`UPDATE otp_verifications SET attempts = attempts + 1 WHERE id = $1`, [challenge.id]);
      throw new HttpException('Invalid OTP code.', HttpStatus.UNAUTHORIZED);
    }
    clearAuthRateLimit(rlKey);

    await pool.query(`UPDATE otp_verifications SET verified_at = NOW() WHERE id = $1`, [challenge.id]);
    await pool.query(`UPDATE employees SET last_login_at = NOW() WHERE id = $1`, [challenge.employee_id]);

    const sessionId = crypto.randomUUID();
    const sessionClaims = {
      sub: challenge.employee_id,
      role: challenge.role,
      code: challenge.employee_code,
      sid: sessionId,
      companyId: challenge.company_id || '',
      isSuperAdmin: false,
      assignedSite: String(challenge.assigned_site_name || '').trim(),
      permissions: [],
    };
    const accessToken = signSessionJwt(sessionClaims);
    const refreshToken = signRefreshJwt(sessionClaims);

    await pool.query(
      `INSERT INTO user_sessions (id, employee_id, employee_code, role, token_hash, device_label, expires_at)
       VALUES ($1, $2, $3, $4, $5, $6, NOW() + INTERVAL '24 hours')`,
      [
        sessionId,
        challenge.employee_id,
        challenge.employee_code,
        challenge.role,
        hashSessionToken(accessToken),
        body.deviceLabel || 'Android Mobile',
      ],
    );

    const activeShiftRes = await pool.query(
      `SELECT * FROM shifts WHERE employee_id = $1 AND status = 'ACTIVE' ORDER BY server_login_at DESC LIMIT 1`,
      [challenge.employee_id],
    );

    return {
      accessToken,
      refreshToken,
      user: {
        id: challenge.employee_id,
        employeeCode: challenge.employee_code,
        fullName: challenge.full_name,
        role: challenge.role,
        phoneNumber: challenge.contact_number,
        assignedFloor: challenge.assigned_floor_name,
        assignedArea: challenge.assigned_area_name,
      },
      activeShift: activeShiftRes.rows[0] || null,
      serverTimestampMs: Date.now(),
    };
  }

  // ============================================================
  // PART 1.2: TWO-STEP PHONE + OTP APPLICATION LOGOUT (Preserves Active Shift!)
  // ============================================================
  @Post('auth/logout/otp/request')
  async requestAppLogoutOtp(
    @Headers('authorization') authHeader: string,
    @Body() body: { phoneNumber: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    const { rows } = await pool.query(`SELECT * FROM employees WHERE id = $1 LIMIT 1`, [claims.sub]);
    const user = rows[0];
    if (!user || !phonesMatch(String(user.contact_number || ''), body.phoneNumber || '')) {
      throw new HttpException(
        'Enter your registered mobile number to verify application logout.',
        HttpStatus.BAD_REQUEST,
      );
    }

    const digits = normalizePhoneDigits(body.phoneNumber);
    const otp = generateNumericOtp();
    const expiryMinutes = getOtpExpiryMinutes();
    await pool.query(
      `INSERT INTO otp_verifications (employee_id, employee_code, phone_number, purpose, otp_hash, expires_at, max_attempts)
       VALUES ($1, $2, $3, 'APP_LOGOUT', $4, $5, 5)`,
      [user.id, user.employee_code, digits, hashOtp(otp, digits), new Date(Date.now() + expiryMinutes * 60_000)],
    );

    const sms = await dispatchSmsOtp(user.contact_number, otp, 'APP_LOGOUT');
    return {
      success: true,
      message: 'App logout OTP issued. Active shifts remain preserved on the server.',
      deliveryChannel: sms.channel,
      devPreviewOtp: !sms.delivered && isDevPreviewOtpAllowed() ? otp : undefined,
    };
  }

  @Post('auth/logout/otp/verify')
  async verifyAppLogoutOtp(
    @Headers('authorization') authHeader: string,
    @Body() body: { phoneNumber: string; otp: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    const digits = normalizePhoneDigits(body.phoneNumber || '');
    const otpCode = (body.otp || '').trim();

    const otpRes = await pool.query(
      `SELECT * FROM otp_verifications
        WHERE employee_id = $1 AND phone_number = $2 AND purpose = 'APP_LOGOUT' AND verified_at IS NULL
        ORDER BY created_at DESC LIMIT 1`,
      [claims.sub, digits],
    );
    const challenge = otpRes.rows[0];
    if (!challenge || new Date(challenge.expires_at).getTime() < Date.now()) {
      throw new HttpException('Logout OTP missing or expired.', HttpStatus.UNAUTHORIZED);
    }
    if (challenge.attempts >= challenge.max_attempts) {
      throw new HttpException('Maximum OTP attempts reached.', HttpStatus.TOO_MANY_REQUESTS);
    }
    if (!verifyOtpHashConstantTime(otpCode, digits, String(challenge.otp_hash || ''))) {
      await pool.query(`UPDATE otp_verifications SET attempts = attempts + 1 WHERE id = $1`, [challenge.id]);
      throw new HttpException('Invalid logout OTP.', HttpStatus.UNAUTHORIZED);
    }

    await pool.query(`UPDATE otp_verifications SET verified_at = NOW() WHERE id = $1`, [challenge.id]);
    if (claims.sid) {
      revokeSessionInMemory(claims.sid);
      await pool.query(`UPDATE user_sessions SET revoked_at = NOW() WHERE id = $1`, [claims.sid]);
    }

    // Active shift is INTENTIONALLY preserved in `shifts` table!
    const activeShift = await pool.query(
      `SELECT *, EXTRACT(EPOCH FROM (nine_hour_unlock_at - NOW()))::int AS remaining_unlock_seconds
         FROM shifts WHERE employee_id = $1 AND status = 'ACTIVE' LIMIT 1`,
      [claims.sub],
    );

    const activeRow = activeShift.rows[0] || null;
    if (activeRow && claims.role === 'EMPLOYEE' && Number(activeRow.remaining_unlock_seconds || 0) > 0) {
      await this.notifySupervisorsOfEarlyLogout(
        activeRow,
        'App Logout Before 9h (Shift Still Active)',
        'Staff logged out of mobile app before completing 9-hour shift.',
      );
    }

    return {
      loggedOutOfApp: true,
      activeShiftPreserved: activeShift.rows.length > 0,
      activeShift: activeRow,
    };
  }

  @Post('auth/logout')
  async directLogout(@Headers('authorization') authHeader: string) {
    const claims = verifyBearerToken(authHeader);
    if (claims.sid) {
      revokeSessionInMemory(claims.sid);
      await pool
        .query(`UPDATE user_sessions SET revoked_at = NOW() WHERE id = $1`, [claims.sid])
        .catch(() => undefined);
    }
    return { success: true, revokedSessionId: claims.sid || null };
  }

  @Post('auth/refresh')
  async refreshSession(@Body() body: { refreshToken: string }) {
    const claims = verifyRefreshToken(body.refreshToken || '');
    const { rows } = await pool.query(`SELECT * FROM employees WHERE id = $1 LIMIT 1`, [claims.sub]);
    const user = rows[0];
    if (!user || !user.is_active) {
      if (claims.sid) revokeSessionInMemory(claims.sid);
      throw new HttpException('Account deactivated or revoked.', HttpStatus.UNAUTHORIZED);
    }
    const nextClaims = {
      sub: user.id,
      role: user.role,
      code: user.employee_code,
      sid: claims.sid || crypto.randomUUID(),
      companyId: user.company_id || claims.companyId || '',
      isSuperAdmin: Boolean(user.is_super_admin) || claims.isSuperAdmin === true,
      assignedSite: String(user.assigned_site_name || claims.assignedSite || '').trim(),
      permissions: claims.permissions || [],
    };
    return {
      accessToken: signSessionJwt(nextClaims),
      refreshToken: signRefreshJwt(nextClaims),
      serverTimestampMs: Date.now(),
    };
  }

  // ============================================================
  // PART 1.3: ADMIN ID + PASSWORD LOGIN (Scrypt Server-Side Hashing + Brute-Force Lockout)
  // ============================================================
  @Post('auth/admin/login')
  async adminLogin(@Body() body: { adminId: string; password: string }) {
    const cleanId = (body.adminId || '').trim();
    const rawPassword = body.password || '';
    if (!cleanId || !rawPassword) {
      throw new HttpException('Admin ID and password are required.', HttpStatus.BAD_REQUEST);
    }

    const rlKey = `admin-login:${cleanId.toUpperCase()}`;
    assertAuthRateLimitAllowed(rlKey, 5, 15);

    const { rows } = await pool.query(
      `SELECT * FROM employees WHERE UPPER(employee_code) = UPPER($1) AND role = 'ADMIN' LIMIT 1`,
      [cleanId],
    );
    const admin = rows[0];
    if (!admin || !admin.is_active) {
      recordAuthFailure(rlKey, 5, 15);
      throw new HttpException('Invalid administrator account.', HttpStatus.UNAUTHORIZED);
    }

    const envOverride = process.env.ADMIN_BOOTSTRAP_PASSWORD?.trim();
    const passwordMatches =
      (envOverride && rawPassword === envOverride) || verifyPasswordHash(rawPassword, admin.password_hash);

    if (!passwordMatches) {
      recordAuthFailure(rlKey, 5, 15);
      throw new HttpException('Invalid administrator credentials.', HttpStatus.UNAUTHORIZED);
    }
    clearAuthRateLimit(rlKey);

    if (!String(admin.password_hash).startsWith('scrypt$')) {
      await pool.query(`UPDATE employees SET password_hash = $2, last_login_at = NOW() WHERE id = $1`, [
        admin.id,
        hashPasswordScrypt(rawPassword),
      ]);
    } else {
      await pool.query(`UPDATE employees SET last_login_at = NOW() WHERE id = $1`, [admin.id]);
    }

    const isSuperAdmin =
      Boolean(admin.is_super_admin) || String(admin.employee_code || '').toLowerCase() === 'admin';
    const assignedSite = String(admin.assigned_site_name || '').trim();
    const permissions = isSuperAdmin ? ['ALL'] : parsePermissionsCsv(admin.admin_permissions_csv);
    const sessionId = crypto.randomUUID();
    const adminClaims = {
      sub: admin.id,
      role: 'ADMIN',
      code: admin.employee_code,
      sid: sessionId,
      companyId: admin.company_id || '',
      isSuperAdmin,
      assignedSite,
      permissions,
    };

    const accessToken = signSessionJwt(adminClaims);
    const refreshToken = signRefreshJwt(adminClaims);

    await pool
      .query(
        `INSERT INTO admin_activity_logs (admin_id, admin_code, company_id, assigned_site_name, event_type, detail, actor_code)
         VALUES ($1, $2, $3, $4, 'LOGIN', $5, $2)`,
        [
          admin.id,
          admin.employee_code,
          admin.company_id || '',
          assignedSite,
          `Admin portal login (${isSuperAdmin ? 'Super Admin' : admin.company_name || 'Company Admin'}).`,
        ],
      )
      .catch(() => undefined);

    return {
      accessToken,
      refreshToken,
      isSuperAdmin,
      user: {
        id: admin.id,
        employeeCode: admin.employee_code,
        fullName: admin.full_name,
        role: admin.role,
        isSuperAdmin,
        companyId: admin.company_id || '',
        companyName: admin.company_name || '',
        assignedSiteName: assignedSite,
        permissions,
      },
      serverTimestampMs: Date.now(),
    };
  }

  // ============================================================
  // PART 2: SHIFT ATTENDANCE (Server-Time 9-Hour Lock + Admin Emergency Unlock)
  // ============================================================
  @Post('shifts/login')
  async shiftLogin(
    @Headers('authorization') authHeader: string,
    @Body() body: { floorName?: string; areaName?: string; deviceLocalTimestampMs?: number },
  ) {
    const claims = verifyBearerToken(authHeader);
    const empRes = await pool.query(`SELECT * FROM employees WHERE id = $1 LIMIT 1`, [claims.sub]);
    const emp = empRes.rows[0];
    if (!emp || !emp.is_active) {
      throw new HttpException('Active staff account required.', HttpStatus.FORBIDDEN);
    }

    const existing = await pool.query(
      `SELECT * FROM shifts WHERE employee_id = $1 AND status = 'ACTIVE' LIMIT 1`,
      [emp.id],
    );
    if (existing.rows[0]) {
      return {
        shift: existing.rows[0],
        serverTimestampMs: Date.now(),
        alreadyActive: true,
      };
    }

    const floorName = (body.floorName || emp.assigned_floor_name || '7th Floor').trim();
    const areaName = (body.areaName || emp.assigned_area_name || 'Pantry').trim();
    const floorRow = (
      await pool.query(`SELECT id FROM floors WHERE name = $1 AND is_active = TRUE LIMIT 1`, [floorName])
    ).rows[0];

    const deviceLocal = body.deviceLocalTimestampMs ? new Date(body.deviceLocalTimestampMs) : null;
    const inserted = await pool.query(
      `INSERT INTO shifts
        (employee_id, employee_code, employee_name, floor_id, floor_name, area_name,
         server_login_at, device_local_login_at, nine_hour_unlock_at, status)
       VALUES ($1, $2, $3, $4, $5, $6, NOW(), $7, NOW() + INTERVAL '9 hours', 'ACTIVE')
       RETURNING *`,
      [emp.id, emp.employee_code, emp.full_name, floorRow?.id ?? null, floorName, areaName, deviceLocal],
    );

    return {
      shift: inserted.rows[0],
      serverTimestampMs: Date.now(),
      alreadyActive: false,
    };
  }

  @Get('shifts/current')
  async getCurrentShift(@Headers('authorization') authHeader: string) {
    const claims = verifyBearerToken(authHeader);
    const res = await pool.query(
      `SELECT *, EXTRACT(EPOCH FROM (nine_hour_unlock_at - NOW()))::int AS remaining_unlock_seconds
         FROM shifts
        WHERE employee_id = $1 AND status = 'ACTIVE'
        ORDER BY server_login_at DESC LIMIT 1`,
      [claims.sub],
    );
    const shift = res.rows[0] || null;
    const remainingSec = shift ? Math.max(0, Number(shift.remaining_unlock_seconds || 0)) : 0;
    return {
      shift,
      canNormalLogout: shift ? shift.emergency_unlocked || remainingSec <= 0 : false,
      remainingUnlockSeconds: shift?.emergency_unlocked ? 0 : remainingSec,
      serverTimestampMs: Date.now(),
    };
  }

  @Post('shifts/logout')
  async shiftLogout(@Headers('authorization') authHeader: string) {
    const claims = verifyBearerToken(authHeader);
    const activeRes = await pool.query(
      `SELECT *, EXTRACT(EPOCH FROM (nine_hour_unlock_at - NOW()))::int AS remaining_unlock_seconds
         FROM shifts
        WHERE employee_id = $1 AND status = 'ACTIVE'
        ORDER BY server_login_at DESC LIMIT 1`,
      [claims.sub],
    );
    const shift = activeRes.rows[0];
    if (!shift) {
      throw new HttpException('No active shift found.', HttpStatus.BAD_REQUEST);
    }

    const remainingSec = Math.max(0, Number(shift.remaining_unlock_seconds || 0));
    if (!shift.emergency_unlocked && remainingSec > 0) {
      const hrs = Math.floor(remainingSec / 3600);
      const mins = Math.floor((remainingSec % 3600) / 60);
      await this.notifySupervisorsOfEarlyLogout(
        shift,
        'Early Shift Logout Attempted (Blocked)',
        `Attempted shift logout with ${hrs}h ${mins}m remaining before 9 hours.`,
      );
      throw new HttpException(
        `Normal shift logout unlocks after 9 hours (${hrs}h ${mins}m remaining). Supervisor has been notified. Ask Admin for Emergency Unlock if urgent.`,
        HttpStatus.FORBIDDEN,
      );
    }

    const closed = await pool.query(
      `UPDATE shifts SET status = 'COMPLETED', server_logout_at = NOW() WHERE id = $1 RETURNING *`,
      [shift.id],
    );

    // If shift was closed before 9 hours (e.g., via Admin Emergency Unlock), notify Supervisor phone immediately
    if (remainingSec > 0) {
      await this.notifySupervisorsOfEarlyLogout(
        { ...shift, server_logout_at: closed.rows[0]?.server_logout_at || new Date() },
        'Early Shift Logout Completed (<9h)',
        shift.emergency_unlock_reason || 'Admin Emergency Unlock',
      );
    }

    return {
      shift: closed.rows[0],
      serverTimestampMs: Date.now(),
    };
  }

  private async notifySupervisorsOfEarlyLogout(
    shift: Record<string, any>,
    eventType: string,
    reason: string,
  ): Promise<void> {
    try {
      const empRes = await pool.query(
        `SELECT employee_code, full_name, contact_number, department FROM employees WHERE id = $1 LIMIT 1`,
        [shift.employee_id],
      );
      const emp = empRes.rows[0] || {};
      const loginAt = new Date(shift.server_login_at);
      const now = new Date();
      const unlockAt = shift.nine_hour_unlock_at
        ? new Date(shift.nine_hour_unlock_at)
        : new Date(loginAt.getTime() + NINE_HOURS_MS);

      const workedMs = Math.max(0, now.getTime() - loginAt.getTime());
      const workedHrs = Math.floor(workedMs / 3_600_000);
      const workedMins = Math.floor((workedMs % 3_600_000) / 60_000);
      const shortMs = Math.max(0, unlockAt.getTime() - now.getTime());
      const shortHrs = Math.floor(shortMs / 3_600_000);
      const shortMins = Math.floor((shortMs % 3_600_000) / 60_000);

      const staffCode = emp.employee_code || shift.employee_code;
      const staffName = emp.full_name || shift.employee_name;
      const staffPhone = emp.contact_number || 'Not registered';
      const floorArea = [shift.floor_name, shift.area_name].filter(Boolean).join(' • ') || 'Assigned Floor';

      const title = `Early Logout (<9h) • ${staffCode}`;
      const body =
        `${staffName} (${staffCode}) • Mobile: ${staffPhone} • ${floorArea} • ` +
        `Shift Login: ${loginAt.toISOString()} • Logout: ${now.toISOString()} • ` +
        `Worked: ${workedHrs}h ${workedMins}m (${shortHrs}h ${shortMins}m short of 9h) • ` +
        `${eventType}${reason ? ` — ${reason}` : ''}`;

      const supervisorsRes = await pool.query(
        `SELECT id FROM employees WHERE role IN ('SUPERVISOR', 'ADMIN') AND is_active = TRUE`,
      );
      for (const sup of supervisorsRes.rows) {
        await pool.query(
          `INSERT INTO notifications (recipient_id, recipient_role, floor_name, title, body, sound_enabled, delivery_status)
           VALUES ($1, 'SUPERVISOR', $2, $3, $4, TRUE, 'SENT')`,
          [sup.id, shift.floor_name || null, title, body],
        );
      }

      const tokenRes = await pool.query(
        `SELECT dt.push_token
           FROM device_tokens dt
           JOIN employees e ON e.id = dt.employee_id
          WHERE e.role = 'SUPERVISOR' AND e.is_active = TRUE AND dt.is_valid = TRUE`,
      );
      if (tokenRes.rows.length > 0) {
        await dispatchFcmPush(
          tokenRes.rows.map((r) => String(r.push_token)),
          title,
          body,
          {
            type: 'EARLY_LOGOUT_UNDER_9H',
            staffId: String(shift.employee_id),
            staffCode: String(staffCode),
            staffName: String(staffName),
            mobileNumber: String(staffPhone),
            floorName: String(shift.floor_name || ''),
            areaName: String(shift.area_name || ''),
            workedMinutes: String(Math.floor(workedMs / 60_000)),
            shortfallMinutes: String(Math.floor(shortMs / 60_000)),
          },
        );
      }
    } catch {
      // Never block logout flow if push notification delivery encounters a transient error
    }
  }

  @Get('admin/shifts')
  async adminListShifts(@Headers('authorization') authHeader: string) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const [shiftsRes, unlocksRes] = await Promise.all([
      pool.query(
        `SELECT *, EXTRACT(EPOCH FROM (nine_hour_unlock_at - NOW()))::int AS remaining_unlock_seconds
           FROM shifts ORDER BY server_login_at DESC LIMIT 200`,
      ),
      pool.query(`SELECT * FROM emergency_unlocks ORDER BY unlocked_at DESC LIMIT 100`),
    ]);
    return {
      shifts: shiftsRes.rows,
      emergencyUnlocks: unlocksRes.rows,
      nineHoursMs: NINE_HOURS_MS,
      serverTimestampMs: Date.now(),
    };
  }

  @Post('admin/shifts/:shiftId/emergency-unlock')
  async adminEmergencyUnlock(
    @Headers('authorization') authHeader: string,
    @Param('shiftId') shiftId: string,
    @Body() body: { reason: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const reason = (body.reason || '').trim();
    if (reason.length < 4) {
      throw new HttpException('Emergency unlock reason is required (min 4 characters).', HttpStatus.BAD_REQUEST);
    }

    const shiftRes = await pool.query(`SELECT * FROM shifts WHERE id = $1 AND status = 'ACTIVE' LIMIT 1`, [shiftId]);
    const shift = shiftRes.rows[0];
    if (!shift) {
      throw new HttpException('Active shift not found.', HttpStatus.NOT_FOUND);
    }

    await pool.query(
      `UPDATE shifts SET emergency_unlocked = TRUE, emergency_unlock_reason = $2 WHERE id = $1`,
      [shift.id, reason],
    );
    const unlockRec = await pool.query(
      `INSERT INTO emergency_unlocks (shift_id, employee_id, employee_code, employee_name, admin_id, admin_code, reason)
       VALUES ($1, $2, $3, $4, $5, $6, $7) RETURNING *`,
      [shift.id, shift.employee_id, shift.employee_code, shift.employee_name, claims.sub, claims.code, reason],
    );
    await pool.query(
      `INSERT INTO notifications (recipient_id, recipient_role, title, body, sound_enabled, delivery_status)
       VALUES ($1, 'EMPLOYEE', 'Emergency Shift Logout Unlocked', $2, TRUE, 'SENT')`,
      [shift.employee_id, `Admin ${claims.code} unlocked early shift logout. Reason: ${reason}`],
    );

    const tokensRes = await pool.query(
      `SELECT push_token FROM device_tokens WHERE employee_id = $1 AND is_valid = TRUE`,
      [shift.employee_id],
    );
    await dispatchFcmPush(
      tokensRes.rows.map((r) => String(r.push_token)),
      'Emergency Shift Logout Unlocked',
      `Admin ${claims.code} unlocked your shift logout: ${reason}`,
      { shiftId: String(shift.id) },
    );

    return { emergencyUnlock: unlockRec.rows[0], shiftUnlocked: true };
  }

  // ============================================================
  // PART 3: ADMIN STAFF MANAGEMENT (Emp ID + Registered Mobile Number + Role + Floor)
  // ============================================================
  @Get('admin/staff')
  async adminListStaff(@Headers('authorization') authHeader: string) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const { rows } = await pool.query(
      `SELECT e.id, e.employee_code, e.full_name, e.contact_number, e.role, e.department, e.designation,
              e.assigned_floor_name, e.assigned_area_name, e.is_active, e.created_at, e.last_login_at,
              e.movement_monitoring_enabled, e.shift_name,
              s.id AS active_shift_id, s.status AS current_shift_status, s.server_login_at
         FROM employees e
         LEFT JOIN LATERAL (
           SELECT id, status, server_login_at FROM shifts
            WHERE employee_id = e.id AND status = 'ACTIVE'
            ORDER BY server_login_at DESC LIMIT 1
         ) s ON TRUE
        WHERE e.role IN ('EMPLOYEE', 'SUPERVISOR')
        ORDER BY e.employee_code ASC`,
    );
    return { staff: rows };
  }

  @Post('admin/staff')
  async adminCreateStaff(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      employeeCode: string;
      fullName: string;
      phoneNumber: string;
      role?: string;
      department?: string;
      designation?: string;
      assignedFloorName?: string;
      assignedAreaName?: string;
      password?: string;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const code = (body.employeeCode || '').trim().toUpperCase();
    const name = (body.fullName || '').trim();
    const phone = (body.phoneNumber || '').trim();
    const role = body.role === 'SUPERVISOR' ? 'SUPERVISOR' : 'EMPLOYEE';
    if (!code || !name || normalizePhoneDigits(phone).length < 10) {
      throw new HttpException('Provide Employee ID, Full Name, and valid 10-digit mobile number.', HttpStatus.BAD_REQUEST);
    }

    const hash = hashPasswordScrypt(body.password || crypto.randomBytes(12).toString('hex'));
    const { rows } = await pool.query(
      `INSERT INTO employees
        (employee_code, full_name, department, designation, shift_name, password_hash, role,
         contact_number, assigned_floor_name, assigned_area_name, is_active)
       VALUES ($1, $2, $3, $4, 'Day Shift 09:00-18:00', $5, $6, $7, $8, $9, TRUE)
       RETURNING id, employee_code, full_name, contact_number, role, assigned_floor_name, assigned_area_name, is_active`,
      [
        code,
        name,
        body.department || 'Operations',
        body.designation || (role === 'SUPERVISOR' ? 'Floor Supervisor' : 'Housekeeping Staff'),
        hash,
        role,
        phone,
        body.assignedFloorName || '7th Floor',
        body.assignedAreaName || 'Pantry',
      ],
    );
    return { staff: rows[0] };
  }

  @Put('admin/staff/:id')
  async adminUpdateStaff(
    @Headers('authorization') authHeader: string,
    @Param('id') staffId: string,
    @Body()
    body: {
      fullName?: string;
      phoneNumber?: string;
      role?: string;
      assignedFloorName?: string;
      assignedAreaName?: string;
      isActive?: boolean;
      movementMonitoringEnabled?: boolean;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const { rows } = await pool.query(
      `UPDATE employees
          SET full_name = COALESCE($2, full_name),
              contact_number = COALESCE($3, contact_number),
              role = COALESCE($4, role),
              assigned_floor_name = COALESCE($5, assigned_floor_name),
              assigned_area_name = COALESCE($6, assigned_area_name),
              is_active = COALESCE($7, is_active),
              movement_monitoring_enabled = COALESCE($8, movement_monitoring_enabled)
        WHERE id = $1
      RETURNING id, employee_code, full_name, contact_number, role, assigned_floor_name, assigned_area_name, is_active, movement_monitoring_enabled`,
      [
        staffId,
        body.fullName ?? null,
        body.phoneNumber ?? null,
        body.role ?? null,
        body.assignedFloorName ?? null,
        body.assignedAreaName ?? null,
        typeof body.isActive === 'boolean' ? body.isActive : null,
        typeof body.movementMonitoringEnabled === 'boolean' ? body.movementMonitoringEnabled : null,
      ],
    );
    if (!rows[0]) throw new HttpException('Staff not found.', HttpStatus.NOT_FOUND);
    return { staff: rows[0] };
  }

  @Delete('admin/staff/:id')
  async adminDeactivateOrDeleteStaff(
    @Headers('authorization') authHeader: string,
    @Param('id') staffId: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    // Retention-safe deactivation preserves historical shift & complaint audit records
    await pool.query(`UPDATE employees SET is_active = FALSE WHERE id = $1`, [staffId]);
    await pool.query(`UPDATE user_sessions SET revoked_at = NOW() WHERE employee_id = $1 AND revoked_at IS NULL`, [
      staffId,
    ]);
    return { deactivated: true };
  }

  // ============================================================
  // DEVICE TOKENS & NOTIFICATIONS
  // ============================================================
  @Post('devices/token')
  async registerDeviceToken(
    @Headers('authorization') authHeader: string,
    @Body() body: { pushToken: string; platform?: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    const token = (body.pushToken || '').trim();
    if (!token) throw new HttpException('pushToken required.', HttpStatus.BAD_REQUEST);
    await pool.query(
      `INSERT INTO device_tokens (employee_id, employee_code, platform, push_token, is_valid, updated_at)
       VALUES ($1, $2, $3, $4, TRUE, NOW())
       ON CONFLICT (push_token) DO UPDATE SET employee_id = EXCLUDED.employee_id, is_valid = TRUE, updated_at = NOW()`,
      [claims.sub, claims.code, body.platform || 'ANDROID', token],
    );
    return { registered: true };
  }

  @Get('notifications')
  async getMyNotifications(@Headers('authorization') authHeader: string) {
    const claims = verifyBearerToken(authHeader);
    const { rows } = await pool.query(
      `SELECT * FROM notifications WHERE recipient_id = $1 ORDER BY created_at DESC LIMIT 60`,
      [claims.sub],
    );
    return { notifications: rows };
  }
}
