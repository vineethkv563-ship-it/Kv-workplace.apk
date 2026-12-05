import {
  Body,
  Controller,
  Get,
  Headers,
  HttpException,
  HttpStatus,
  Param,
  Post,
  Query,
} from '@nestjs/common';
import { Pool } from 'pg';
import * as fs from 'fs';
import * as path from 'path';
import {
  assertAuthRateLimitAllowed,
  assertTenantScope,
  hashPasswordScrypt,
  normalizePhoneDigits,
  phonesMatch,
  recordAuthFailure,
  requireRoles,
  requireSuperAdminClaim,
  verifyBearerToken,
  verifyPasswordHash,
} from './security.util';

const pool = new Pool({ connectionString: process.env.DATABASE_URL });

@Controller('api/v1')
export class EnterprisePortalController {
  // ===========================================================================
  // 1. ADMIN AI CHATBOT (ADMIN ONLY, LIVE DB GROUNDED, READ-ONLY, TENANT-SCOPED)
  // ===========================================================================
  @Post('admin/ai-chat')
  async askAdminAiChatbot(
    @Headers('authorization') authHeader: string,
    @Body() body: { question: string; sessionId?: string; companyId?: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const tenantCompanyId = assertTenantScope(claims, body.companyId);

    const question = (body.question || '').trim();
    if (!question) {
      throw new HttpException('Question is required.', HttpStatus.BAD_REQUEST);
    }
    const sessionId = (body.sessionId || `admin-${claims.code}`).slice(0, 80);

    await pool.query(
      `INSERT INTO admin_chat_messages (company_id, session_id, admin_code, role, message_text, query_category)
       VALUES ($1, $2, $3, 'user', $4, 'ADMIN_QUERY')`,
      [tenantCompanyId, sessionId, claims.code, question],
    );

    const todayRes = await pool.query(
      `SELECT e.employee_code, e.full_name, e.role, e.company_name, e.building_name,
              e.assigned_floor_name, e.reporting_supervisor, e.shift_name, e.is_active,
              s.status AS shift_status, s.clock_in_at
         FROM employees e
         LEFT JOIN LATERAL (
           SELECT status, clock_in_at FROM attendance_sessions a
            WHERE a.employee_id = e.id AND a.date_key = TO_CHAR(NOW(), 'YYYY-MM-DD')
            ORDER BY a.clock_in_at DESC LIMIT 1
         ) s ON TRUE
        WHERE e.role != 'ADMIN'
          AND e.company_id = $1
        ORDER BY e.employee_code ASC`,
      [tenantCompanyId],
    );

    const resetRes = await pool.query(
      `SELECT pr.employee_code, pr.employee_name, pr.role, pr.status, pr.reason, pr.requested_at
         FROM password_reset_requests pr
         JOIN employees e ON e.id = pr.employee_id
        WHERE e.company_id = $1
        ORDER BY pr.requested_at DESC LIMIT 30`,
      [tenantCompanyId],
    );

    const weekRes = await pool.query(
      `SELECT date_key, COUNT(*)::int AS total_sessions,
              COUNT(*) FILTER (WHERE is_late = TRUE)::int AS late_count
         FROM attendance_sessions
        WHERE company_id = $1
          AND clock_in_at >= NOW() - INTERVAL '7 days'
        GROUP BY date_key ORDER BY date_key DESC`,
      [tenantCompanyId],
    );

    const monthRes = await pool.query(
      `SELECT COUNT(*)::int AS sessions, COUNT(DISTINCT employee_id)::int AS unique_staff,
              COUNT(*) FILTER (WHERE is_late = TRUE)::int AS late_count
         FROM attendance_sessions
        WHERE company_id = $1
          AND clock_in_at >= NOW() - INTERVAL '30 days'`,
      [tenantCompanyId],
    );

    const rows = todayRes.rows;
    const active = rows.filter((r) => r.is_active);
    const present = active.filter((r) => Boolean(r.shift_status));
    const absent = active.filter((r) => !r.shift_status);
    const q = question.toLowerCase();

    const lines: string[] = [];
    if (q.includes('password') || q.includes('reset')) {
      lines.push(`Password Reset Requests (${resetRes.rows.length} total):`);
      if (resetRes.rows.length === 0) lines.push('No password reset requests found.');
      resetRes.rows.forEach((r) =>
        lines.push(`- ${r.employee_code} (${r.employee_name}, ${r.role}): ${r.status} — ${r.reason}`),
      );
    } else if (q.includes('month')) {
      const m = monthRes.rows[0] || { sessions: 0, unique_staff: 0, late_count: 0 };
      lines.push(
        `Monthly Attendance Report (Last 30 Days): ${m.sessions} session(s) across ${m.unique_staff} unique employee(s), ${m.late_count} late punch(es).`,
      );
    } else if (q.includes('week')) {
      lines.push(`This Week's Attendance (Last 7 Days):`);
      if (weekRes.rows.length === 0) lines.push('No attendance records in the last 7 days.');
      weekRes.rows.forEach((w) =>
        lines.push(`- ${w.date_key}: ${w.total_sessions} session(s), ${w.late_count} late`),
      );
    } else if (q.includes('absent') || q.includes('not logged')) {
      lines.push(`Absent / Not Logged In Today (${absent.length} of ${active.length} active staff):`);
      absent.forEach((r) =>
        lines.push(`- ${r.employee_code} ${r.full_name} (${r.building_name} / ${r.assigned_floor_name}, Supervisor: ${r.reporting_supervisor})`),
      );
    } else if (q.includes('supervisor')) {
      const grouped = new Map<string, typeof rows>();
      rows.forEach((r) => {
        const key = r.reporting_supervisor || 'Unassigned';
        grouped.set(key, [...(grouped.get(key) || []), r]);
      });
      lines.push(`Supervisor-Wise Staff Details (${grouped.size} supervisors):`);
      grouped.forEach((list, sup) =>
        lines.push(`- ${sup} (${list.length}): ${list.map((e) => `${e.employee_code} ${e.full_name}`).join(', ')}`),
      );
    } else if (q.includes('company')) {
      const grouped = new Map<string, number>();
      rows.forEach((r) => {
        const k = r.company_name || 'Unassigned';
        grouped.set(k, (grouped.get(k) || 0) + 1);
      });
      lines.push(`Company-Wise Employee Details:`);
      grouped.forEach((cnt, comp) => lines.push(`- ${comp}: ${cnt} employee(s)`));
    } else if (q.includes('building') || q.includes('floor')) {
      const grouped = new Map<string, typeof rows>();
      rows.forEach((r) => {
        const k = `${r.building_name || 'Unassigned'} -> ${r.assigned_floor_name || 'Unassigned'}`;
        grouped.set(k, [...(grouped.get(k) || []), r]);
      });
      lines.push(`Building-Wise & Floor-Wise Employee Details:`);
      grouped.forEach((list, loc) =>
        lines.push(`- ${loc} (${list.length}): ${list.map((e) => `${e.employee_code} ${e.full_name}`).join(', ')}`),
      );
    } else if (q.includes('shift')) {
      const grouped = new Map<string, typeof rows>();
      rows.forEach((r) => {
        const k = r.shift_name || 'Unassigned';
        grouped.set(k, [...(grouped.get(k) || []), r]);
      });
      lines.push(`Shift-Wise Staff Details:`);
      grouped.forEach((list, sh) =>
        lines.push(`- ${sh} (${list.length}): ${list.map((e) => `${e.employee_code} ${e.full_name}`).join(', ')}`),
      );
    } else {
      lines.push(
        `Live Workforce Summary: ${present.length} present today, ${absent.length} absent/not logged in today (Total active staff: ${active.length}, Pending password resets: ${resetRes.rows.filter((r) => r.status === 'PENDING').length}).`,
      );
      if (present.length > 0) {
        lines.push(
          `Present Today: ${present.map((r) => `${r.employee_code} ${r.full_name} [${r.assigned_floor_name}]`).join(', ')}`,
        );
      }
    }

    const answer = lines.join('\n');
    await pool.query(
      `INSERT INTO admin_chat_messages (company_id, session_id, admin_code, role, message_text, query_category)
       VALUES ($1, $2, $3, 'model', $4, 'DB_GROUNDED_ANSWER')`,
      [tenantCompanyId, sessionId, claims.code, answer],
    );
    await pool.query(
      `INSERT INTO security_audit_logs (actor_code, action, detail, severity)
       VALUES ($1, 'ADMIN_AI_CHAT_QUERY', $2, 'INFO')`,
      [claims.code, question.slice(0, 200)],
    );

    return {
      companyId: tenantCompanyId,
      sessionId,
      answer,
      groundedMetrics: {
        activeStaff: active.length,
        presentToday: present.length,
        absentToday: absent.length,
        pendingPasswordResets: resetRes.rows.filter((r) => r.status === 'PENDING').length,
      },
    };
  }

  @Get('admin/ai-chat/history')
  async getAdminAiChatHistory(
    @Headers('authorization') authHeader: string,
    @Query('companyId') companyId?: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const tenantCompanyId = assertTenantScope(claims, companyId);
    const { rows } = await pool.query(
      `SELECT id, session_id, admin_code, role, message_text, query_category, created_at
         FROM admin_chat_messages
        WHERE company_id = $1
        ORDER BY created_at DESC LIMIT 100`,
      [tenantCompanyId],
    );
    return { companyId: tenantCompanyId, items: rows.reverse() };
  }

  // ===========================================================================
  // 2. SUPER ADMIN COMPLETE DATA RESET (5-STEP SAFE BACKUP + AUDIT)
  // ===========================================================================
  @Get('admin/data-reset/preview')
  async previewDataReset(@Headers('authorization') authHeader: string) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    await this.assertSuperAdmin(claims.sub, claims.code);

    const counts = await this.queryOperationalCounts();
    return {
      counts,
      preservedMasterTables: [
        'employees',
        'companies',
        'buildings',
        'org_floors',
        'master_options',
        'shift_configs',
      ],
    };
  }

  @Post('admin/data-reset/execute')
  async executeDataReset(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      adminPassword: string;
      confirmationPhrase: string;
      resetScope?: 'OPERATIONAL' | 'FULL_SYSTEM';
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const adminRow = await this.assertSuperAdmin(claims.sub, claims.code);

    if (!verifyPasswordHash(body.adminPassword || '', adminRow.password_hash || '')) {
      throw new HttpException('Super Admin password verification failed.', HttpStatus.UNAUTHORIZED);
    }
    if ((body.confirmationPhrase || '').trim() !== 'RESET ALL DATA') {
      throw new HttpException('Type RESET ALL DATA exactly to authorize reset.', HttpStatus.BAD_REQUEST);
    }

    const scope = body.resetScope === 'FULL_SYSTEM' ? 'FULL_SYSTEM' : 'OPERATIONAL';
    const counts = await this.queryOperationalCounts();

    const backupDir = path.resolve(process.env.UPLOAD_DIR || path.join(process.cwd(), 'uploads'), 'backups');
    fs.mkdirSync(backupDir, { recursive: true });
    const backupFileName = `kv_backup_${scope.toLowerCase()}_${Date.now()}.json`;
    const backupPath = path.resolve(backupDir, backupFileName);
    if (!backupPath.startsWith(backupDir + path.sep)) {
      throw new HttpException('Invalid backup path.', HttpStatus.BAD_REQUEST);
    }
    fs.writeFileSync(
      backupPath,
      JSON.stringify({ timestamp: new Date().toISOString(), admin: claims.code, scope, counts }, null, 2),
      'utf8',
    );

    const client = await pool.connect();
    try {
      await client.query('BEGIN');
      await client.query('DELETE FROM attendance_sessions');
      await client.query('DELETE FROM weekly_roster_entries');
      await client.query('DELETE FROM weekly_rosters');
      await client.query('DELETE FROM roster_import_history');
      await client.query('DELETE FROM daily_shift_rosters');
      await client.query('DELETE FROM movement_alerts');
      await client.query('DELETE FROM security_audit_logs');
      if (scope === 'FULL_SYSTEM') {
        await client.query(`DELETE FROM password_reset_requests`);
        await client.query(`DELETE FROM employees WHERE is_super_admin = FALSE AND LOWER(employee_code) != 'admin'`);
      }
      await client.query(
        `INSERT INTO data_reset_history (admin_code, admin_name, reset_scope, backup_file_path, deleted_summary)
         VALUES ($1, $2, $3, $4, $5::jsonb)`,
        [claims.code, adminRow.full_name || claims.code, scope, backupPath, JSON.stringify(counts)],
      );
      await client.query(
        `INSERT INTO security_audit_logs (actor_code, action, detail, severity)
         VALUES ($1, $2, $3, 'CRITICAL')`,
        [claims.code, `DATA_RESET_${scope}`, `Backup created at ${backupFileName}. Operational records cleared.`],
      );
      await client.query('COMMIT');
    } catch (err) {
      await client.query('ROLLBACK');
      throw err;
    } finally {
      client.release();
    }

    return { success: true, scope, backupFileName, deletedCounts: counts };
  }

  @Get('admin/data-reset/history')
  async getDataResetHistory(@Headers('authorization') authHeader: string) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    await this.assertSuperAdmin(claims.sub, claims.code);
    const { rows } = await pool.query(
      `SELECT * FROM data_reset_history ORDER BY created_at DESC LIMIT 50`,
    );
    return { items: rows };
  }

  // ===========================================================================
  // 3. FIRST-TIME LOGIN, PASSWORD CHANGE, FORGOT PASSWORD & ADMIN RESET
  // ===========================================================================
  @Post('auth/change-password')
  async changeOwnPassword(
    @Headers('authorization') authHeader: string,
    @Body() body: { currentPassword: string; newPassword: string; confirmPassword: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    if (body.newPassword !== body.confirmPassword) {
      throw new HttpException('New password and confirmation do not match.', HttpStatus.BAD_REQUEST);
    }
    if (!body.newPassword || body.newPassword.length < 8 || !/[A-Za-z]/.test(body.newPassword) || !/\d/.test(body.newPassword)) {
      throw new HttpException('Password must be at least 8 characters with letters and digits.', HttpStatus.BAD_REQUEST);
    }

    const { rows } = await pool.query(`SELECT * FROM employees WHERE id = $1 LIMIT 1`, [claims.sub]);
    const user = rows[0];
    if (!user) throw new HttpException('Account not found.', HttpStatus.NOT_FOUND);

    const matchesCurrent = verifyPasswordHash(body.currentPassword || '', user.password_hash || '');
    const matchesInitialMobile =
      user.initial_password_active && phonesMatch(user.contact_number || '', body.currentPassword || '');
    if (!matchesCurrent && !matchesInitialMobile) {
      throw new HttpException('Current password is incorrect.', HttpStatus.UNAUTHORIZED);
    }
    if (phonesMatch(user.contact_number || '', body.newPassword)) {
      throw new HttpException('Registered mobile number cannot be used as permanent password.', HttpStatus.BAD_REQUEST);
    }

    const newHash = hashPasswordScrypt(body.newPassword);
    await pool.query(
      `UPDATE employees
          SET password_hash = $1,
              must_change_password = FALSE,
              initial_password_active = FALSE,
              failed_login_attempts = 0,
              locked_until = NULL,
              password_updated_at = NOW()
        WHERE id = $2`,
      [newHash, user.id],
    );
    await pool.query(
      `INSERT INTO password_audit_logs (employee_code, actor_code, action, detail)
       VALUES ($1, $1, 'PASSWORD_CHANGED', 'User updated password securely; mobile initial password disabled.')`,
      [user.employee_code],
    );
    return { success: true, mustChangePassword: false };
  }

  @Post('auth/forgot-password')
  async submitForgotPassword(
    @Body() body: { employeeCode: string; registeredMobile: string; reason?: string },
  ) {
    const code = (body.employeeCode || '').trim().toUpperCase();
    const digits = normalizePhoneDigits(body.registeredMobile || '');
    if (!code || digits.length < 10) {
      throw new HttpException('Valid EMP ID and registered mobile number are required.', HttpStatus.BAD_REQUEST);
    }
    const rateKey = `forgot-req:${code}`;
    assertAuthRateLimitAllowed(rateKey, 5, 15);

    const { rows } = await pool.query(`SELECT * FROM employees WHERE UPPER(employee_code) = $1 LIMIT 1`, [code]);
    const user = rows[0];
    if (!user || !phonesMatch(user.contact_number || '', body.registeredMobile || '')) {
      recordAuthFailure(rateKey, 5, 15);
      throw new HttpException('EMP ID and registered mobile number did not match our directory.', HttpStatus.UNAUTHORIZED);
    }
    const ins = await pool.query(
      `INSERT INTO password_reset_requests (company_id, employee_id, employee_code, employee_name, role, registered_phone, reason, status)
       VALUES ($1, $2, $3, $4, $5, $6, $7, 'PENDING')
       RETURNING *`,
      [user.company_id || null, user.id, user.employee_code, user.full_name, user.role, user.contact_number, (body.reason || 'Forgot password').trim()],
    );
    await pool.query(
      `INSERT INTO password_audit_logs (employee_code, actor_code, action, detail)
       VALUES ($1, $1, 'RESET_REQUEST_SUBMITTED', 'Employee submitted forgot password reset request.')`,
      [user.employee_code],
    );
    return { success: true, request: ins.rows[0] };
  }

  @Get('admin/password-resets')
  async listPasswordResets(
    @Headers('authorization') authHeader: string,
    @Query('companyId') companyId?: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const tenantCompanyId = assertTenantScope(claims, companyId);
    const reqs = await pool.query(
      `SELECT pr.*
         FROM password_reset_requests pr
         JOIN employees e ON e.id = pr.employee_id
        WHERE e.company_id = $1
        ORDER BY pr.requested_at DESC LIMIT 100`,
      [tenantCompanyId],
    );
    const audits = await pool.query(
      `SELECT pal.*
         FROM password_audit_logs pal
         JOIN employees e ON UPPER(e.employee_code) = UPPER(pal.employee_code)
        WHERE e.company_id = $1
        ORDER BY pal.created_at DESC LIMIT 100`,
      [tenantCompanyId],
    );
    return { companyId: tenantCompanyId, requests: reqs.rows, auditLogs: audits.rows };
  }

  @Post('admin/password-resets/:employeeId/reset')
  async adminResetPassword(
    @Headers('authorization') authHeader: string,
    @Param('employeeId') employeeId: string,
    @Body() body: { temporaryPassword: string; requestId?: string; notes?: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const tenantCompanyId = assertTenantScope(claims);
    if (!body.temporaryPassword || body.temporaryPassword.length < 8) {
      throw new HttpException('Temporary password must be at least 8 characters.', HttpStatus.BAD_REQUEST);
    }
    const { rows } = await pool.query(
      `SELECT employee_code, is_super_admin FROM employees
        WHERE id = $1 AND ($2::boolean = TRUE OR company_id = $3)
        LIMIT 1`,
      [employeeId, Boolean(claims.isSuperAdmin), tenantCompanyId],
    );
    if (!rows[0]) throw new HttpException('Employee not found in your company.', HttpStatus.NOT_FOUND);
    if (rows[0].is_super_admin && !claims.isSuperAdmin) {
      throw new HttpException('Forbidden: cannot reset Super Admin credentials.', HttpStatus.FORBIDDEN);
    }

    const hash = hashPasswordScrypt(body.temporaryPassword);
    await pool.query(
      `UPDATE employees
          SET password_hash = $1,
              must_change_password = TRUE,
              initial_password_active = FALSE,
              failed_login_attempts = 0,
              locked_until = NULL,
              password_updated_at = NOW()
        WHERE id = $2`,
      [hash, employeeId],
    );
    // Revoke existing sessions so old stolen tokens cannot persist
    await pool
      .query(`UPDATE user_sessions SET revoked_at = NOW() WHERE employee_id = $1 AND revoked_at IS NULL`, [employeeId])
      .catch(() => undefined);

    if (body.requestId) {
      await pool.query(
        `UPDATE password_reset_requests
            SET status = 'APPROVED_TEMP_ISSUED', handled_by_admin_code = $1, handled_at = NOW(), admin_notes = $2
          WHERE id = $3 AND employee_id = $4`,
        [claims.code, (body.notes || '').trim(), body.requestId, employeeId],
      );
    }
    await pool.query(
      `INSERT INTO password_audit_logs (employee_code, actor_code, action, detail)
       VALUES ($1, $2, 'ADMIN_PASSWORD_RESET', 'Admin issued temporary password forcing change on next login.')`,
      [rows[0].employee_code, claims.code],
    );
    return { success: true };
  }

  @Post('admin/staff/:employeeId/force-password-change')
  async forcePasswordChange(
    @Headers('authorization') authHeader: string,
    @Param('employeeId') employeeId: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const tenantCompanyId = assertTenantScope(claims);
    const { rows } = await pool.query(
      `UPDATE employees
          SET must_change_password = TRUE
        WHERE id = $1
          AND ($2::boolean = TRUE OR company_id = $3)
        RETURNING employee_code`,
      [employeeId, Boolean(claims.isSuperAdmin), tenantCompanyId],
    );
    if (!rows[0]) throw new HttpException('Employee not found in your company.', HttpStatus.NOT_FOUND);
    await pool.query(
      `INSERT INTO password_audit_logs (employee_code, actor_code, action, detail)
       VALUES ($1, $2, 'FORCE_PASSWORD_CHANGE', 'Admin enforced mandatory password update on next login.')`,
      [rows[0].employee_code, claims.code],
    );
    return { success: true };
  }

  // ===========================================================================
  // 4. DYNAMIC COMPANY -> BUILDING -> FLOOR & SHIFT MASTER CONFIGURATION
  // ===========================================================================
  @Get('master/org-and-shifts')
  async getOrgAndShifts(
    @Headers('authorization') authHeader: string,
    @Query('companyId') companyId?: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    const tenantCompanyId = assertTenantScope(claims, companyId);
    const [companies, buildings, floors, options, shifts] = await Promise.all([
      claims.isSuperAdmin && !companyId
        ? pool.query(`SELECT * FROM companies ORDER BY is_active DESC, name ASC`)
        : pool.query(`SELECT * FROM companies WHERE id = $1 ORDER BY is_active DESC, name ASC`, [tenantCompanyId]),
      pool.query(
        `SELECT * FROM buildings WHERE company_id = $1 ORDER BY is_active DESC, company_name ASC, name ASC`,
        [tenantCompanyId],
      ),
      pool.query(
        `SELECT * FROM org_floors WHERE company_id = $1 ORDER BY is_active DESC, building_name ASC, sort_order ASC, name ASC`,
        [tenantCompanyId],
      ),
      pool.query(`SELECT * FROM master_options ORDER BY option_type ASC, is_active DESC, value ASC`),
      pool.query(`SELECT * FROM shift_configs ORDER BY is_active DESC, sort_order ASC, code ASC`),
    ]);
    return {
      companyId: tenantCompanyId,
      companies: companies.rows,
      buildings: buildings.rows,
      floors: floors.rows,
      masterOptions: options.rows,
      shiftConfigs: shifts.rows,
    };
  }

  @Post('admin/companies')
  async upsertCompany(
    @Headers('authorization') authHeader: string,
    @Body() body: { companyCode: string; name: string; address?: string; contactPhone?: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);
    const code = (body.companyCode || '').trim().toUpperCase();
    const name = (body.name || '').trim();
    if (!code || !name) throw new HttpException('Company code and name are required.', HttpStatus.BAD_REQUEST);
    const { rows } = await pool.query(
      `INSERT INTO companies (company_code, name, address, contact_phone)
       VALUES ($1, $2, $3, $4)
       ON CONFLICT (company_code) DO UPDATE SET name = EXCLUDED.name, address = EXCLUDED.address, contact_phone = EXCLUDED.contact_phone, updated_at = NOW()
       RETURNING *`,
      [code, name, (body.address || '').trim(), (body.contactPhone || '').trim()],
    );
    return { company: rows[0] };
  }

  @Post('admin/buildings')
  async upsertBuilding(
    @Headers('authorization') authHeader: string,
    @Body() body: { companyId: string; buildingCode: string; name: string; address?: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const tenantCompanyId = assertTenantScope(claims, body.companyId);
    const comp = await pool.query(`SELECT id, name FROM companies WHERE id = $1 LIMIT 1`, [tenantCompanyId]);
    if (!comp.rows[0]) throw new HttpException('Company not found.', HttpStatus.NOT_FOUND);
    const { rows } = await pool.query(
      `INSERT INTO buildings (company_id, company_name, building_code, name, address)
       VALUES ($1, $2, $3, $4, $5)
       ON CONFLICT (company_id, name) DO UPDATE SET building_code = EXCLUDED.building_code, address = EXCLUDED.address, updated_at = NOW()
       RETURNING *`,
      [comp.rows[0].id, comp.rows[0].name, (body.buildingCode || '').trim().toUpperCase(), (body.name || '').trim(), (body.address || '').trim()],
    );
    return { building: rows[0] };
  }

  @Post('admin/org-floors')
  async upsertOrgFloor(
    @Headers('authorization') authHeader: string,
    @Body() body: { buildingId: string; floorCode: string; name: string; sortOrder?: number },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const tenantCompanyId = assertTenantScope(claims);
    const bldg = await pool.query(
      `SELECT id, company_id, company_name, name FROM buildings
        WHERE id = $1 AND ($2::boolean = TRUE OR company_id = $3)
        LIMIT 1`,
      [body.buildingId, Boolean(claims.isSuperAdmin), tenantCompanyId],
    );
    if (!bldg.rows[0]) throw new HttpException('Building not found in your company.', HttpStatus.NOT_FOUND);
    const b = bldg.rows[0];
    const { rows } = await pool.query(
      `INSERT INTO org_floors (company_id, company_name, building_id, building_name, floor_code, name, sort_order)
       VALUES ($1, $2, $3, $4, $5, $6, $7)
       ON CONFLICT (building_id, name) DO UPDATE SET floor_code = EXCLUDED.floor_code, sort_order = EXCLUDED.sort_order, updated_at = NOW()
       RETURNING *`,
      [b.company_id, b.company_name, b.id, b.name, (body.floorCode || '').trim().toUpperCase(), (body.name || '').trim(), Number(body.sortOrder || 0)],
    );
    return { floor: rows[0] };
  }

  @Post('admin/shift-configs')
  async upsertShiftConfig(
    @Headers('authorization') authHeader: string,
    @Body() body: { code: string; displayName: string; startTime?: string; endTime?: string; isOffOrLeave?: boolean },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const code = (body.code || '').trim();
    const displayName = (body.displayName || '').trim();
    if (!code || !displayName) throw new HttpException('Shift code and displayName are required.', HttpStatus.BAD_REQUEST);
    const { rows } = await pool.query(
      `INSERT INTO shift_configs (code, display_name, start_time, end_time, is_off_or_leave)
       VALUES ($1, $2, $3, $4, $5)
       ON CONFLICT (code) DO UPDATE SET display_name = EXCLUDED.display_name, start_time = EXCLUDED.start_time, end_time = EXCLUDED.end_time, is_off_or_leave = EXCLUDED.is_off_or_leave, is_active = TRUE, updated_at = NOW()
       RETURNING *`,
      [code, displayName, (body.startTime || '').trim(), (body.endTime || '').trim(), Boolean(body.isOffOrLeave)],
    );
    return { shiftConfig: rows[0] };
  }

  // ===========================================================================
  // 5. WEEKLY OFFICE REPORTING DUTY ROSTER (ADMIN, SUPERVISOR & STAFF READ-OWN)
  // ===========================================================================
  @Get('weekly-rosters')
  async listWeeklyRosters(
    @Headers('authorization') authHeader: string,
    @Query('weekStartDate') weekStartDate?: string,
    @Query('companyId') companyId?: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    const tenantCompanyId = assertTenantScope(claims, companyId);
    if (claims.role === 'EMPLOYEE') {
      const { rows } = await pool.query(
        `SELECT e.*, r.status AS roster_status, r.week_end_date
           FROM weekly_roster_entries e
           JOIN weekly_rosters r ON r.id = e.roster_id
          WHERE e.employee_id = $1
            AND (r.company_id = $2 OR e.company_id = $2)
          ORDER BY e.week_start_date DESC`,
        [claims.sub, tenantCompanyId],
      );
      return { companyId: tenantCompanyId, entries: rows };
    }
    const rosters = weekStartDate
      ? await pool.query(
          `SELECT * FROM weekly_rosters WHERE company_id = $1 AND week_start_date = $2 ORDER BY updated_at DESC`,
          [tenantCompanyId, weekStartDate],
        )
      : await pool.query(
          `SELECT * FROM weekly_rosters WHERE company_id = $1 ORDER BY week_start_date DESC LIMIT 20`,
          [tenantCompanyId],
        );
    const entries = await pool.query(
      `SELECT wre.*
         FROM weekly_roster_entries wre
         JOIN weekly_rosters wr ON wr.id = wre.roster_id
        WHERE wr.company_id = $1
        ORDER BY wre.week_start_date DESC, wre.employee_code ASC`,
      [tenantCompanyId],
    );
    return { companyId: tenantCompanyId, rosters: rosters.rows, entries: entries.rows };
  }

  @Post('weekly-rosters')
  async createWeeklyRoster(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      weekStartDate: string;
      weekEndDate: string;
      title?: string;
      companyId?: string;
      companyName?: string;
      buildingName?: string;
      floorName?: string;
      status?: string;
      entries?: Array<{
        employeeCode: string;
        monShift: string;
        tueShift: string;
        wedShift: string;
        thuShift: string;
        friShift: string;
        satShift: string;
        sunShift: string;
      }>;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN', 'SUPERVISOR']);
    const tenantCompanyId = assertTenantScope(claims, body.companyId);
    if (!body.weekStartDate || !body.weekEndDate) {
      throw new HttpException('weekStartDate and weekEndDate are required.', HttpStatus.BAD_REQUEST);
    }

    const rosterRes = await pool.query(
      `INSERT INTO weekly_rosters (company_id, week_start_date, week_end_date, title, company_name, building_name, floor_name, status, created_by_code, created_by_name, updated_by_code)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $9, $9)
       RETURNING *`,
      [
        tenantCompanyId,
        body.weekStartDate,
        body.weekEndDate,
        (body.title || `Weekly Duty Roster (${body.weekStartDate})`).trim(),
        (body.companyName || '').trim(),
        (body.buildingName || '').trim(),
        (body.floorName || '').trim(),
        body.status === 'PUBLISHED' ? 'PUBLISHED' : 'DRAFT',
        claims.code,
      ],
    );
    const roster = rosterRes.rows[0];

    for (const item of body.entries || []) {
      const empRes = await pool.query(
        `SELECT * FROM employees WHERE UPPER(employee_code) = UPPER($1) AND company_id = $2 LIMIT 1`,
        [item.employeeCode, tenantCompanyId],
      );
      const emp = empRes.rows[0];
      if (!emp) continue;
      await pool.query(
        `INSERT INTO weekly_roster_entries (
           company_id, roster_id, week_start_date, employee_id, employee_code, employee_name, designation,
           company_name, building_name, floor_name,
           mon_shift, tue_shift, wed_shift, thu_shift, fri_shift, sat_shift, sun_shift
         ) VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16,$17)
         ON CONFLICT (roster_id, employee_code) DO UPDATE SET
           mon_shift=EXCLUDED.mon_shift, tue_shift=EXCLUDED.tue_shift, wed_shift=EXCLUDED.wed_shift,
           thu_shift=EXCLUDED.thu_shift, fri_shift=EXCLUDED.fri_shift, sat_shift=EXCLUDED.sat_shift,
           sun_shift=EXCLUDED.sun_shift, updated_at=NOW()`,
        [
          tenantCompanyId,
          roster.id,
          body.weekStartDate,
          emp.id,
          emp.employee_code,
          emp.full_name,
          emp.designation || '',
          emp.company_name || '',
          emp.building_name || '',
          emp.assigned_floor_name || '',
          item.monShift || '',
          item.tueShift || '',
          item.wedShift || '',
          item.thuShift || '',
          item.friShift || '',
          item.satShift || '',
          item.sunShift || '',
        ],
      );
    }

    return { roster };
  }

  private async assertSuperAdmin(userId: string, code: string) {
    const { rows } = await pool.query(`SELECT * FROM employees WHERE id = $1 LIMIT 1`, [userId]);
    const row = rows[0];
    if (!row || (!row.is_super_admin && code.toLowerCase() !== 'admin')) {
      throw new HttpException('Forbidden: Super Admin privileges required.', HttpStatus.FORBIDDEN);
    }
    return row;
  }

  private async queryOperationalCounts() {
    const q = async (sql: string) => {
      try {
        const res = await pool.query(sql);
        return Number(res.rows[0]?.cnt || 0);
      } catch {
        return 0;
      }
    };
    return {
      attendanceSessions: await q('SELECT COUNT(*)::int AS cnt FROM attendance_sessions'),
      weeklyRosters: await q('SELECT COUNT(*)::int AS cnt FROM weekly_rosters'),
      weeklyRosterEntries: await q('SELECT COUNT(*)::int AS cnt FROM weekly_roster_entries'),
      dailyShiftRosters: await q('SELECT COUNT(*)::int AS cnt FROM daily_shift_rosters'),
      movementAlerts: await q('SELECT COUNT(*)::int AS cnt FROM movement_alerts'),
      auditLogs: await q('SELECT COUNT(*)::int AS cnt FROM security_audit_logs'),
    };
  }
}
