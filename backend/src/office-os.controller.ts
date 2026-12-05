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
  Res,
} from '@nestjs/common';
import crypto from 'crypto';
import { Pool } from 'pg';
import ExcelJS from 'exceljs';
import type { Response } from 'express';
import {
  assertAuthRateLimitAllowed,
  assertTenantScope,
  clearAuthRateLimit,
  hashSessionToken,
  parsePermissionsCsv,
  recordAuthFailure,
  signRefreshJwt,
  signSessionJwt,
  verifyBearerToken,
  verifyPasswordHash,
} from './security.util';

const pool = new Pool({
  connectionString: process.env.DATABASE_URL,
});

function verifyBearer(authHeader?: string) {
  return verifyBearerToken(authHeader);
}

@Controller('api/v1')
export class OfficeOsController {
  @Get('health')
  async health() {
    const dbRes = await pool.query('SELECT NOW() AS ts');
    return {
      status: 'ok',
      service: 'KV Workplace NestJS API',
      version: '1.2.0',
      database: 'PostgreSQL Connected',
      timestamp: dbRes.rows[0].ts,
    };
  }

  @Post('auth/login')
  async login(
    @Body()
    body: {
      identifier: string;
      password: string;
      portal: string;
      companyCode?: string;
      companyId?: string;
    },
  ) {
    const identifierKey = (body.identifier || '').trim().toUpperCase();
    const rateKey = `portal-login:${(body.companyCode || body.companyId || 'ANY').toUpperCase()}:${identifierKey}`;
    assertAuthRateLimitAllowed(rateKey);

    // 1. Verify active company before authenticating any user
    const code = (body.companyCode || '').trim().toUpperCase();
    const companyRes = body.companyId
      ? await pool.query(
          `SELECT id, company_code, name, is_active, company_status FROM companies WHERE id = $1 LIMIT 1`,
          [body.companyId],
        )
      : code
        ? await pool.query(
            `SELECT id, company_code, name, is_active, company_status FROM companies WHERE UPPER(company_code) = $1 LIMIT 1`,
            [code],
          )
        : { rows: [] };

    const company = companyRes.rows[0];
    if (!company) {
      recordAuthFailure(rateKey);
      throw new HttpException('Valid verified company is required before login.', HttpStatus.BAD_REQUEST);
    }
    if (!company.is_active || company.company_status !== 'ACTIVE') {
      throw new HttpException('Company Account Inactive', HttpStatus.FORBIDDEN);
    }

    const { rows } = await pool.query(
      'SELECT * FROM employees WHERE UPPER(employee_code) = UPPER($1) LIMIT 1',
      [body.identifier?.trim() || ''],
    );
    const user = rows[0];
    if (!user || !user.is_active) {
      recordAuthFailure(rateKey);
      throw new HttpException('Account not found or suspended', HttpStatus.UNAUTHORIZED);
    }
    if (user.role !== body.portal) {
      recordAuthFailure(rateKey);
      throw new HttpException('Portal role mismatch', HttpStatus.FORBIDDEN);
    }

    // 2. Enforce strict multi-tenant company membership (Super Admin can manage any active company)
    const isSuperAdmin =
      user.role === 'ADMIN' &&
      (user.is_super_admin === true || String(user.employee_code || '').toLowerCase() === 'admin');
    const belongsToCompany =
      (user.company_id && user.company_id === company.id) ||
      String(user.company_name || '').trim().toLowerCase() ===
        String(company.name || '').trim().toLowerCase();

    if (!isSuperAdmin && !belongsToCompany) {
      recordAuthFailure(rateKey);
      throw new HttpException(
        'Forbidden: account does not belong to the verified company.',
        HttpStatus.FORBIDDEN,
      );
    }

    if (!verifyPasswordHash(body.password || '', user.password_hash || '')) {
      recordAuthFailure(rateKey);
      throw new HttpException('Invalid credentials', HttpStatus.UNAUTHORIZED);
    }

    clearAuthRateLimit(rateKey);

    const assignedSite = String(user.assigned_site_name || '').trim();
    const permissions = isSuperAdmin
      ? ['ALL']
      : user.role === 'ADMIN'
        ? parsePermissionsCsv(user.admin_permissions_csv)
        : [];

    const sessionId = crypto.randomUUID();
    const tokenClaims = {
      sub: user.id,
      role: user.role,
      code: user.employee_code,
      sid: sessionId,
      companyId: company.id,
      companyCode: company.company_code,
      isSuperAdmin,
      assignedSite,
      permissions,
    };
    const accessToken = signSessionJwt(tokenClaims);
    const refreshToken = signRefreshJwt(tokenClaims);

    await pool
      .query(
        `INSERT INTO user_sessions (id, employee_id, employee_code, role, company_id, token_hash, refresh_token_hash, device_label, expires_at)
         VALUES ($1, $2, $3, $4, $5, $6, $7, 'KV Workplace Portal Login', NOW() + INTERVAL '30 days')`,
        [
          sessionId,
          user.id,
          user.employee_code,
          user.role,
          company.id,
          hashSessionToken(accessToken),
          hashSessionToken(refreshToken),
        ],
      )
      .catch(() => undefined);

    return {
      accessToken,
      refreshToken,
      sessionId,
      userId: user.id,
      employeeCode: user.employee_code,
      fullName: user.full_name,
      role: user.role,
      companyId: company.id,
      companyCode: company.company_code,
      companyName: company.name,
      assignedSiteName: assignedSite,
      permissions,
      isSuperAdmin,
    };
  }

  @Post('sync/batch')
  async syncBatch(
    @Headers('authorization') authHeader: string,
    @Body()
    payload: {
      attendance: Array<Record<string, unknown>>;
      locationPings: Array<Record<string, unknown>>;
      callDurations: Array<Record<string, unknown>>;
      devices: Array<Record<string, unknown>>;
    },
  ) {
    const claims = verifyBearer(authHeader);
    const tenantCompanyId = assertTenantScope(claims);
    const acceptedAttendanceIds: string[] = [];
    const acceptedLocationIds: string[] = [];
    const acceptedCallIds: string[] = [];
    const acceptedDeviceIds: string[] = [];

    const assertOwnedRecord = (recordEmployeeId: unknown) => {
      if (claims.role === 'EMPLOYEE' && String(recordEmployeeId || '') !== claims.sub) {
        throw new HttpException(
          'Forbidden: staff may only synchronize their own attendance and telemetry records.',
          HttpStatus.FORBIDDEN,
        );
      }
    };

    for (const s of payload.attendance ?? []) {
      assertOwnedRecord(s.employeeId);
      await pool.query(
        `INSERT INTO attendance_sessions
          (id, company_id, employee_id, employee_code, date_key, clock_in_at, clock_out_at, break_minutes,
           status, clock_in_lat, clock_in_lng, within_geofence, site_name, is_late)
         VALUES ($1,$2,$3,$4,$5,to_timestamp($6/1000.0),CASE WHEN $7 IS NULL THEN NULL ELSE to_timestamp($7/1000.0) END,$8,$9,$10,$11,$12,$13,$14)
         ON CONFLICT (id) DO UPDATE SET
           clock_out_at = EXCLUDED.clock_out_at,
           break_minutes = EXCLUDED.break_minutes,
           status = EXCLUDED.status,
           synced_at = NOW()
         WHERE attendance_sessions.company_id = EXCLUDED.company_id`,
        [
          s.id,
          tenantCompanyId,
          claims.role === 'EMPLOYEE' ? claims.sub : s.employeeId,
          claims.role === 'EMPLOYEE' ? claims.code : s.employeeCode,
          s.dateKey,
          s.clockInAt,
          s.clockOutAt ?? null,
          s.breakMinutes,
          s.status,
          s.clockInLat ?? null,
          s.clockInLng ?? null,
          s.withinGeofence,
          s.siteName,
          s.isLate,
        ],
      );
      acceptedAttendanceIds.push(String(s.id));
    }

    for (const p of payload.locationPings ?? []) {
      assertOwnedRecord(p.employeeId);
      await pool.query(
        `INSERT INTO location_pings
          (id, company_id, employee_id, session_id, latitude, longitude, accuracy_meters,
           distance_to_site_meters, within_geofence, provider, recorded_at)
         VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,to_timestamp($11/1000.0))
         ON CONFLICT (id) DO NOTHING`,
        [
          p.id,
          tenantCompanyId,
          claims.role === 'EMPLOYEE' ? claims.sub : p.employeeId,
          p.sessionId ?? null,
          p.latitude,
          p.longitude,
          p.accuracyMeters,
          p.distanceToSiteMeters,
          p.withinGeofence,
          p.provider,
          p.recordedAt,
        ],
      );
      acceptedLocationIds.push(String(p.id));
    }

    for (const c of payload.callDurations ?? []) {
      assertOwnedRecord(c.employeeId);
      await pool.query(
        `INSERT INTO call_duration_logs
          (id, company_id, employee_id, session_id, direction, category, duration_seconds,
           source, started_at, ended_at, privacy_masked)
         VALUES ($1,$2,$3,$4,$5,$6,$7,$8,to_timestamp($9/1000.0),to_timestamp($10/1000.0),$11)
         ON CONFLICT (id) DO NOTHING`,
        [
          c.id,
          tenantCompanyId,
          claims.role === 'EMPLOYEE' ? claims.sub : c.employeeId,
          c.sessionId ?? null,
          c.direction,
          c.category,
          c.durationSeconds,
          c.source,
          c.startedAt,
          c.endedAt,
          c.privacyMasked,
        ],
      );
      acceptedCallIds.push(String(c.id));
    }

    for (const d of payload.devices ?? []) {
      assertOwnedRecord(d.employeeId);
      await pool.query(
        `INSERT INTO managed_devices
          (id, company_id, employee_id, device_model, manufacturer, android_version, security_patch,
           is_work_profile, is_screen_lock_secured, is_encrypted, compliance_status, last_seen_at)
         VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,to_timestamp($12/1000.0))
         ON CONFLICT (id) DO UPDATE SET
           security_patch = EXCLUDED.security_patch,
           is_work_profile = EXCLUDED.is_work_profile,
           compliance_status = EXCLUDED.compliance_status,
           last_seen_at = EXCLUDED.last_seen_at
         WHERE managed_devices.company_id = EXCLUDED.company_id`,
        [
          d.id,
          tenantCompanyId,
          claims.role === 'EMPLOYEE' ? claims.sub : d.employeeId,
          d.deviceModel,
          d.manufacturer,
          d.androidVersion,
          d.securityPatch,
          d.isWorkProfile,
          d.isScreenLockSecured,
          d.isEncrypted,
          d.complianceStatus,
          d.lastSeenAt,
        ],
      );
      acceptedDeviceIds.push(String(d.id));
    }

    return {
      acceptedAttendanceIds,
      acceptedLocationIds,
      acceptedCallIds,
      acceptedDeviceIds,
      companyId: tenantCompanyId,
      serverTimestamp: Date.now(),
    };
  }

  @Get('admin/overview')
  async adminOverview(
    @Headers('authorization') authHeader: string,
    @Query('companyId') companyId?: string,
  ) {
    const claims = verifyBearer(authHeader);
    if (claims.role !== 'ADMIN') {
      throw new HttpException('Admin role required', HttpStatus.FORBIDDEN);
    }
    const tenantCompanyId = assertTenantScope(claims, companyId);
    const [employees, attendance, devices, calls] = await Promise.all([
      pool.query(
        'SELECT id, company_id, employee_code, full_name, department, shift_name, shift_start_hour, shift_start_minute, shift_end_hour, shift_end_minute, is_active FROM employees WHERE role = $1 AND company_id = $2 ORDER BY employee_code',
        ['EMPLOYEE', tenantCompanyId],
      ),
      pool.query('SELECT * FROM attendance_sessions WHERE company_id = $1 ORDER BY clock_in_at DESC LIMIT 100', [tenantCompanyId]),
      pool.query('SELECT * FROM managed_devices WHERE company_id = $1 ORDER BY last_seen_at DESC', [tenantCompanyId]),
      pool.query('SELECT * FROM call_duration_logs WHERE company_id = $1 ORDER BY started_at DESC LIMIT 100', [tenantCompanyId]),
    ]);
    return {
      companyId: tenantCompanyId,
      employees: employees.rows,
      attendance: attendance.rows,
      devices: devices.rows,
      calls: calls.rows,
    };
  }

  @Get('housekeeping/overview')
  async housekeepingOverview(
    @Headers('authorization') authHeader: string,
    @Query('companyId') companyId?: string,
  ) {
    const claims = verifyBearer(authHeader);
    if (claims.role !== 'ADMIN' && claims.role !== 'SUPERVISOR') {
      throw new HttpException('Admin or Supervisor role required', HttpStatus.FORBIDDEN);
    }
    const tenantCompanyId = assertTenantScope(claims, companyId);
    const [zones, assignments, scans, complaints] = await Promise.all([
      pool.query('SELECT * FROM housekeeping_zones WHERE is_active = TRUE AND company_id = $1 ORDER BY qr_code ASC', [tenantCompanyId]),
      pool.query('SELECT * FROM floor_assignments WHERE company_id = $1 ORDER BY assigned_at DESC LIMIT 300', [tenantCompanyId]),
      pool.query('SELECT * FROM qr_scan_logs WHERE company_id = $1 ORDER BY scanned_at DESC LIMIT 300', [tenantCompanyId]),
      pool.query('SELECT * FROM cleaning_complaints WHERE company_id = $1 ORDER BY reported_at DESC LIMIT 300', [tenantCompanyId]),
    ]);
    return {
      companyId: tenantCompanyId,
      zones: zones.rows,
      assignments: assignments.rows,
      scans: scans.rows,
      complaints: complaints.rows,
    };
  }

  @Post('housekeeping/zones')
  async createHousekeepingZone(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      qrCode: string;
      building: string;
      floorName: string;
      wing: string;
      areaType: string;
      areaName: string;
      companyId?: string;
    },
  ) {
    const claims = verifyBearer(authHeader);
    if (claims.role !== 'ADMIN') {
      throw new HttpException('Admin role required', HttpStatus.FORBIDDEN);
    }
    const tenantCompanyId = assertTenantScope(claims, body.companyId);
    const secret = crypto.randomBytes(6).toString('hex').toUpperCase();
    const { rows } = await pool.query(
      `INSERT INTO housekeeping_zones (company_id, qr_code, building, floor_name, wing, area_type, area_name, verification_secret)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8) RETURNING *`,
      [tenantCompanyId, body.qrCode.trim().toUpperCase(), body.building, body.floorName, body.wing, body.areaType, body.areaName, secret],
    );
    return rows[0];
  }

  @Post('housekeeping/assignments')
  async assignFloorStaff(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      zoneId: string;
      employeeId: string;
      scheduleType?: string;
      shiftName?: string;
    },
  ) {
    const claims = verifyBearer(authHeader);
    if (claims.role !== 'ADMIN') {
      throw new HttpException('Admin role required', HttpStatus.FORBIDDEN);
    }
    const tenantCompanyId = assertTenantScope(claims);
    const [zoneRes, empRes] = await Promise.all([
      pool.query('SELECT * FROM housekeeping_zones WHERE id = $1 AND ($2::boolean = TRUE OR company_id = $3) LIMIT 1', [
        body.zoneId,
        Boolean(claims.isSuperAdmin),
        tenantCompanyId,
      ]),
      pool.query('SELECT * FROM employees WHERE id = $1 AND ($2::boolean = TRUE OR company_id = $3) LIMIT 1', [
        body.employeeId,
        Boolean(claims.isSuperAdmin),
        tenantCompanyId,
      ]),
    ]);
    const zone = zoneRes.rows[0];
    const emp = empRes.rows[0];
    if (!zone || !emp) {
      throw new HttpException('Zone or employee not found in your company', HttpStatus.NOT_FOUND);
    }
    const effectiveCompanyId = emp.company_id || zone.company_id || tenantCompanyId;
    const todayKey = new Date().toISOString().slice(0, 10);
    const { rows } = await pool.query(
      `INSERT INTO floor_assignments
        (company_id, zone_id, qr_code, building, floor_name, wing, area_name, employee_id, employee_code, employee_name,
         schedule_type, shift_name, assignment_status, assigned_by_code, assigned_by_role, effective_date_key)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,'ASSIGNED',$13,$14,$15) RETURNING *`,
      [
        effectiveCompanyId,
        zone.id,
        zone.qr_code,
        zone.building,
        zone.floor_name,
        zone.wing,
        zone.area_name,
        emp.id,
        emp.employee_code,
        emp.full_name,
        body.scheduleType || 'DAILY',
        body.shiftName || emp.shift_name,
        claims.code,
        claims.role,
        todayKey,
      ],
    );
    return rows[0];
  }

  @Post('housekeeping/scans')
  async recordQrScan(
    @Headers('authorization') authHeader: string,
    @Body() body: { qrCode: string; scanType?: string; optionalLat?: number; optionalLng?: number },
  ) {
    const claims = verifyBearer(authHeader);
    const tenantCompanyId = assertTenantScope(claims);
    const [zoneRes, empRes] = await Promise.all([
      pool.query(
        'SELECT * FROM housekeeping_zones WHERE UPPER(qr_code) = UPPER($1) AND company_id = $2 LIMIT 1',
        [body.qrCode, tenantCompanyId],
      ),
      pool.query('SELECT * FROM employees WHERE id = $1 AND company_id = $2 LIMIT 1', [claims.sub, tenantCompanyId]),
    ]);
    const zone = zoneRes.rows[0];
    const emp = empRes.rows[0];
    if (!zone || !emp) {
      throw new HttpException('Invalid QR code or staff session', HttpStatus.BAD_REQUEST);
    }
    const assignedRes = await pool.query(
      'SELECT id FROM floor_assignments WHERE zone_id = $1 AND employee_id = $2 AND company_id = $3 AND is_active = TRUE LIMIT 1',
      [zone.id, emp.id, tenantCompanyId],
    );
    const isAuthorized = assignedRes.rows.length > 0;
    const todayKey = new Date().toISOString().slice(0, 10);
    const warning = isAuthorized ? '' : `Unassigned floor QR ${zone.qr_code} scanned by ${emp.employee_code}`;
    const { rows } = await pool.query(
      `INSERT INTO qr_scan_logs
        (company_id, employee_id, employee_code, employee_name, zone_id, qr_code, building, floor_name, wing, area_name,
         scan_type, is_authorized, warning_message, date_key, optional_lat, optional_lng)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16) RETURNING *`,
      [
        tenantCompanyId,
        emp.id,
        emp.employee_code,
        emp.full_name,
        zone.id,
        zone.qr_code,
        zone.building,
        zone.floor_name,
        zone.wing,
        zone.area_name,
        body.scanType || 'CHECK_IN',
        isAuthorized,
        warning,
        todayKey,
        body.optionalLat ?? null,
        body.optionalLng ?? null,
      ],
    );
    return rows[0];
  }

  @Post('housekeeping/complaints')
  async createComplaint(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      zoneId: string;
      category: string;
      description: string;
      priority: string;
      beforePhotoUrl?: string;
    },
  ) {
    const claims = verifyBearer(authHeader);
    if (claims.role !== 'SUPERVISOR' && claims.role !== 'ADMIN') {
      throw new HttpException('Supervisor or Admin role required', HttpStatus.FORBIDDEN);
    }
    const tenantCompanyId = assertTenantScope(claims);
    const [zoneRes, reporterRes, assignRes] = await Promise.all([
      pool.query('SELECT * FROM housekeeping_zones WHERE id = $1 AND ($2::boolean = TRUE OR company_id = $3) LIMIT 1', [
        body.zoneId,
        Boolean(claims.isSuperAdmin),
        tenantCompanyId,
      ]),
      pool.query('SELECT * FROM employees WHERE id = $1 LIMIT 1', [claims.sub]),
      pool.query(
        'SELECT * FROM floor_assignments WHERE zone_id = $1 AND company_id = $2 AND is_active = TRUE ORDER BY assigned_at DESC LIMIT 1',
        [body.zoneId, tenantCompanyId],
      ),
    ]);
    const zone = zoneRes.rows[0];
    const reporter = reporterRes.rows[0];
    const assigned = assignRes.rows[0] || null;
    if (!zone || !reporter) {
      throw new HttpException('Zone not found in your company', HttpStatus.NOT_FOUND);
    }
    const slaMinutes = body.priority === 'CRITICAL' ? 20 : body.priority === 'HIGH' ? 45 : body.priority === 'MEDIUM' ? 90 : 180;
    const dueAt = new Date(Date.now() + slaMinutes * 60_000);
    const ticketCode = `CMP-${String(Math.floor(1000 + Math.random() * 9000))}`;
    const { rows } = await pool.query(
      `INSERT INTO cleaning_complaints
        (company_id, ticket_code, zone_id, qr_code, building, floor_name, wing, area_name, category, description, priority,
         before_photo_url, reported_by_id, reported_by_code, reported_by_name,
         assigned_employee_id, assigned_employee_code, assigned_employee_name, status, due_at)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16,$17,$18,'PENDING',$19) RETURNING *`,
      [
        zone.company_id || tenantCompanyId,
        ticketCode,
        zone.id,
        zone.qr_code,
        zone.building,
        zone.floor_name,
        zone.wing,
        zone.area_name,
        body.category,
        body.description,
        body.priority,
        body.beforePhotoUrl ?? null,
        reporter.id,
        reporter.employee_code,
        reporter.full_name,
        assigned?.employee_id ?? null,
        assigned?.employee_code ?? null,
        assigned?.employee_name ?? null,
        dueAt,
      ],
    );
    return rows[0];
  }

  @Get('reports/excel')
  async exportExcel(
    @Headers('authorization') authHeader: string,
    @Query('companyId') companyId: string | undefined,
    @Res() res: Response,
  ) {
    const claims = verifyBearer(authHeader);
    if (claims.role !== 'ADMIN') {
      throw new HttpException('Admin role required', HttpStatus.FORBIDDEN);
    }
    const tenantCompanyId = assertTenantScope(claims, companyId);
    const [attRes, assignRes, scanRes, compRes] = await Promise.all([
      pool.query(
        'SELECT employee_code, date_key, clock_in_at, clock_out_at, break_minutes, status, site_name, within_geofence FROM attendance_sessions WHERE company_id = $1 ORDER BY clock_in_at DESC',
        [tenantCompanyId],
      ),
      pool.query(
        'SELECT qr_code, building, floor_name, wing, area_name, employee_code, employee_name, schedule_type, shift_name, assignment_status, previous_employee_code, is_active FROM floor_assignments WHERE company_id = $1 ORDER BY assigned_at DESC',
        [tenantCompanyId],
      ),
      pool.query(
        'SELECT date_key, employee_code, employee_name, qr_code, floor_name, area_name, scan_type, is_authorized, scanned_at, check_out_at, verified_by_supervisor_code FROM qr_scan_logs WHERE company_id = $1 ORDER BY scanned_at DESC',
        [tenantCompanyId],
      ),
      pool.query(
        'SELECT ticket_code, floor_name, wing, area_name, category, priority, status, reported_by_name, assigned_employee_code, reported_at, due_at, verified_at, rejection_remarks FROM cleaning_complaints WHERE company_id = $1 ORDER BY reported_at DESC',
        [tenantCompanyId],
      ),
    ]);

    const workbook = new ExcelJS.Workbook();
    const sheet = workbook.addWorksheet('Attendance_Summary');
    sheet.columns = [
      { header: 'Employee ID', key: 'employee_code', width: 16 },
      { header: 'Date', key: 'date_key', width: 14 },
      { header: 'Clock In', key: 'clock_in_at', width: 24 },
      { header: 'Clock Out', key: 'clock_out_at', width: 24 },
      { header: 'Break (min)', key: 'break_minutes', width: 14 },
      { header: 'Status', key: 'status', width: 14 },
      { header: 'Site', key: 'site_name', width: 24 },
      { header: 'Geofence', key: 'within_geofence', width: 12 },
    ];
    attRes.rows.forEach((r) => sheet.addRow(r));

    const assignSheet = workbook.addWorksheet('Floor_Assignments');
    assignSheet.columns = [
      { header: 'QR Code', key: 'qr_code', width: 12 },
      { header: 'Building', key: 'building', width: 18 },
      { header: 'Floor', key: 'floor_name', width: 14 },
      { header: 'Wing', key: 'wing', width: 16 },
      { header: 'Area', key: 'area_name', width: 22 },
      { header: 'Employee ID', key: 'employee_code', width: 14 },
      { header: 'Employee Name', key: 'employee_name', width: 22 },
      { header: 'Schedule', key: 'schedule_type', width: 12 },
      { header: 'Status', key: 'assignment_status', width: 14 },
      { header: 'Previous Staff', key: 'previous_employee_code', width: 14 },
      { header: 'Active', key: 'is_active', width: 10 },
    ];
    assignRes.rows.forEach((r) => assignSheet.addRow(r));

    const scanSheet = workbook.addWorksheet('QR_Scan_History');
    scanSheet.columns = [
      { header: 'Date', key: 'date_key', width: 12 },
      { header: 'Employee ID', key: 'employee_code', width: 14 },
      { header: 'Name', key: 'employee_name', width: 20 },
      { header: 'QR Code', key: 'qr_code', width: 12 },
      { header: 'Floor', key: 'floor_name', width: 14 },
      { header: 'Area', key: 'area_name', width: 22 },
      { header: 'Type', key: 'scan_type', width: 14 },
      { header: 'Authorized', key: 'is_authorized', width: 12 },
      { header: 'Check-In', key: 'scanned_at', width: 22 },
      { header: 'Check-Out', key: 'check_out_at', width: 22 },
      { header: 'Verified By', key: 'verified_by_supervisor_code', width: 14 },
    ];
    scanRes.rows.forEach((r) => scanSheet.addRow(r));

    const compSheet = workbook.addWorksheet('Complaints_Report');
    compSheet.columns = [
      { header: 'Ticket', key: 'ticket_code', width: 14 },
      { header: 'Floor', key: 'floor_name', width: 14 },
      { header: 'Wing', key: 'wing', width: 16 },
      { header: 'Area', key: 'area_name', width: 22 },
      { header: 'Category', key: 'category', width: 20 },
      { header: 'Priority', key: 'priority', width: 12 },
      { header: 'Status', key: 'status', width: 20 },
      { header: 'Reported By', key: 'reported_by_name', width: 20 },
      { header: 'Assigned Staff', key: 'assigned_employee_code', width: 14 },
      { header: 'Reported At', key: 'reported_at', width: 22 },
      { header: 'Due At', key: 'due_at', width: 22 },
      { header: 'Verified At', key: 'verified_at', width: 22 },
      { header: 'Remarks', key: 'rejection_remarks', width: 28 },
    ];
    compRes.rows.forEach((r) => compSheet.addRow(r));

    res.setHeader(
      'Content-Type',
      'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    );
    res.setHeader('Content-Disposition', 'attachment; filename="KVWorkplace_Housekeeping_Report.xlsx"');
    await workbook.xlsx.write(res);
    res.end();
  }

  @Get('profiles/:employeeId')
  async getEmployeeProfile(
    @Headers('authorization') authHeader: string,
    @Param('employeeId') employeeId: string,
  ) {
    const claims = verifyBearer(authHeader);
    const tenantCompanyId = assertTenantScope(claims);
    if (claims.role !== 'ADMIN' && claims.sub !== employeeId) {
      throw new HttpException(
        'Access denied: Employees may only view their own profile.',
        HttpStatus.FORBIDDEN,
      );
    }
    const [empRes, contactsRes, historyRes] = await Promise.all([
      pool.query(
        `SELECT id, company_id, employee_code, full_name, department, designation, shift_name,
                photo_path, company_name, work_location, contact_number,
                official_email, date_of_joining, reporting_supervisor, is_active
           FROM employees WHERE id = $1 AND ($2::boolean = TRUE OR company_id = $3) LIMIT 1`,
        [employeeId, Boolean(claims.isSuperAdmin), tenantCompanyId],
      ),
      pool.query(
        'SELECT * FROM family_emergency_contacts WHERE employee_id = $1 ORDER BY updated_at DESC',
        [employeeId],
      ),
      pool.query(
        'SELECT * FROM profile_change_history WHERE employee_id = $1 ORDER BY changed_at DESC LIMIT 20',
        [employeeId],
      ),
    ]);
    if (!empRes.rows[0]) {
      throw new HttpException('Employee not found in verified company', HttpStatus.NOT_FOUND);
    }
    return {
      officialProfile: empRes.rows[0],
      familyContacts: contactsRes.rows,
      changeHistory: historyRes.rows,
    };
  }

  @Put('admin/profiles/:employeeId/official')
  async updateOfficialProfile(
    @Headers('authorization') authHeader: string,
    @Param('employeeId') employeeId: string,
    @Body()
    body: {
      fullName: string;
      designation: string;
      department: string;
      companyName: string;
      workLocation: string;
      contactNumber: string;
      officialEmail: string;
      dateOfJoining: string;
      reportingSupervisor: string;
      photoPath?: string;
    },
  ) {
    const claims = verifyBearer(authHeader);
    if (claims.role !== 'ADMIN') {
      throw new HttpException(
        'Only Administrators may edit official employee details.',
        HttpStatus.FORBIDDEN,
      );
    }
    const tenantCompanyId = assertTenantScope(claims);
    const { rows } = await pool.query(
      `UPDATE employees
          SET full_name = $2,
              designation = $3,
              department = $4,
              company_name = $5,
              work_location = $6,
              contact_number = $7,
              official_email = $8,
              date_of_joining = $9,
              reporting_supervisor = $10,
              photo_path = COALESCE($11, photo_path)
        WHERE id = $1
          AND ($12::boolean = TRUE OR company_id = $13)
      RETURNING id, employee_code, full_name, designation, department`,
      [
        employeeId,
        body.fullName,
        body.designation,
        body.department,
        body.companyName,
        body.workLocation,
        body.contactNumber,
        body.officialEmail,
        body.dateOfJoining,
        body.reportingSupervisor,
        body.photoPath ?? null,
        Boolean(claims.isSuperAdmin),
        tenantCompanyId,
      ],
    );
    if (!rows[0]) {
      throw new HttpException('Employee not found in verified company', HttpStatus.NOT_FOUND);
    }
    await pool.query(
      `INSERT INTO profile_change_history
        (id, employee_id, employee_code, actor_code, actor_role, action, summary)
       VALUES ($1, $2, $3, $4, $5, 'OFFICIAL_PROFILE_UPDATED', $6)`,
      [
        crypto.randomUUID(),
        employeeId,
        rows[0].employee_code,
        claims.code,
        claims.role,
        `Admin updated official profile (${body.designation}, ${body.department}).`,
      ],
    );
    return { updated: rows[0] };
  }

  @Post('profiles/:employeeId/family-contacts')
  async upsertFamilyContact(
    @Headers('authorization') authHeader: string,
    @Param('employeeId') employeeId: string,
    @Body()
    body: {
      id?: string;
      memberName: string;
      relationship: string;
      emergencyPhone: string;
      alternativePhone?: string;
      residentialAddress?: string;
      additionalContactName?: string;
      additionalContactPhone?: string;
    },
  ) {
    const claims = verifyBearer(authHeader);
    const tenantCompanyId = assertTenantScope(claims);
    if (claims.role !== 'ADMIN' && claims.sub !== employeeId) {
      throw new HttpException(
        'Access denied: Cannot modify another employee’s family contacts.',
        HttpStatus.FORBIDDEN,
      );
    }
    const targetEmp = await pool.query(
      `SELECT id, employee_code FROM employees WHERE id = $1 AND ($2::boolean = TRUE OR company_id = $3) LIMIT 1`,
      [employeeId, Boolean(claims.isSuperAdmin), tenantCompanyId],
    );
    if (!targetEmp.rows[0]) {
      throw new HttpException('Employee not found in verified company.', HttpStatus.NOT_FOUND);
    }
    const digits = (body.emergencyPhone || '').replace(/\D/g, '');
    if (digits.length < 10 || digits.length > 15) {
      throw new HttpException('Invalid emergency contact mobile number.', HttpStatus.BAD_REQUEST);
    }
    const contactId = body.id || crypto.randomUUID();
    const { rows } = await pool.query(
      `INSERT INTO family_emergency_contacts
        (id, employee_id, employee_code, member_name, relationship, emergency_phone,
         alternative_phone, residential_address, additional_contact_name, additional_contact_phone, updated_at)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,NOW())
       ON CONFLICT (id) DO UPDATE SET
         member_name = EXCLUDED.member_name,
         relationship = EXCLUDED.relationship,
         emergency_phone = EXCLUDED.emergency_phone,
         alternative_phone = EXCLUDED.alternative_phone,
         residential_address = EXCLUDED.residential_address,
         additional_contact_name = EXCLUDED.additional_contact_name,
         additional_contact_phone = EXCLUDED.additional_contact_phone,
         updated_at = NOW()
       WHERE family_emergency_contacts.employee_id = EXCLUDED.employee_id
       RETURNING *`,
      [
        contactId,
        employeeId,
        targetEmp.rows[0].employee_code,
        body.memberName?.trim(),
        body.relationship?.trim() || 'Other',
        body.emergencyPhone?.trim(),
        body.alternativePhone?.trim() || '',
        body.residentialAddress?.trim() || '',
        body.additionalContactName?.trim() || '',
        body.additionalContactPhone?.trim() || '',
      ],
    );
    return { contact: rows[0] };
  }

  @Delete('profiles/:employeeId/family-contacts/:contactId')
  async deleteFamilyContact(
    @Headers('authorization') authHeader: string,
    @Param('employeeId') employeeId: string,
    @Param('contactId') contactId: string,
  ) {
    const claims = verifyBearer(authHeader);
    const tenantCompanyId = assertTenantScope(claims);
    if (claims.role !== 'ADMIN' && claims.sub !== employeeId) {
      throw new HttpException('Access denied.', HttpStatus.FORBIDDEN);
    }
    const targetEmp = await pool.query(
      `SELECT id FROM employees WHERE id = $1 AND ($2::boolean = TRUE OR company_id = $3) LIMIT 1`,
      [employeeId, Boolean(claims.isSuperAdmin), tenantCompanyId],
    );
    if (!targetEmp.rows[0]) {
      throw new HttpException('Employee not found in verified company.', HttpStatus.NOT_FOUND);
    }
    await pool.query(
      'DELETE FROM family_emergency_contacts WHERE id = $1 AND employee_id = $2',
      [contactId, employeeId],
    );
    return { deleted: true };
  }
}
