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
import { Pool } from 'pg';
import * as fs from 'fs';
import type { Response } from 'express';
import {
  assertTenantScope,
  dispatchFcmPush,
  requireRoles,
  resolveConfinedUploadPath,
  saveValidatedBase64Photo,
  verifyBearerToken,
} from './security.util';

const pool = new Pool({ connectionString: process.env.DATABASE_URL });

@Controller('api/v1')
export class FloorComplaintMovementController {
  // ============================================================
  // PART 4: DYNAMIC FLOOR -> AREA -> LOCATION & CATEGORIES CONFIG
  // ============================================================
  @Get('config/locations')
  async getActiveLocationHierarchy(@Headers('authorization') authHeader: string) {
    verifyBearerToken(authHeader);
    const [floors, areas, locations, categories] = await Promise.all([
      pool.query(`SELECT * FROM floors WHERE is_active = TRUE ORDER BY sort_order ASC, name ASC`),
      pool.query(`SELECT * FROM areas WHERE is_active = TRUE ORDER BY sort_order ASC, name ASC`),
      pool.query(`SELECT * FROM locations WHERE is_active = TRUE ORDER BY sort_order ASC, name ASC`),
      pool.query(`SELECT * FROM complaint_categories WHERE is_active = TRUE ORDER BY sort_order ASC, name ASC`),
    ]);
    return {
      floors: floors.rows,
      areas: areas.rows,
      locations: locations.rows,
      categories: categories.rows,
    };
  }

  @Get('admin/locations/all')
  async adminGetAllLocations(@Headers('authorization') authHeader: string) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const [floors, areas, locations, categories] = await Promise.all([
      pool.query(`SELECT * FROM floors ORDER BY sort_order ASC, name ASC`),
      pool.query(`SELECT * FROM areas ORDER BY sort_order ASC, name ASC`),
      pool.query(`SELECT * FROM locations ORDER BY sort_order ASC, name ASC`),
      pool.query(`SELECT * FROM complaint_categories ORDER BY sort_order ASC, name ASC`),
    ]);
    return {
      floors: floors.rows,
      areas: areas.rows,
      locations: locations.rows,
      categories: categories.rows,
    };
  }

  @Post('admin/floors')
  async adminCreateFloor(
    @Headers('authorization') authHeader: string,
    @Body() body: { name: string; sortOrder?: number },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const name = (body.name || '').trim();
    if (!name) throw new HttpException('Floor name required.', HttpStatus.BAD_REQUEST);
    const { rows } = await pool.query(
      `INSERT INTO floors (name, sort_order, is_active) VALUES ($1, $2, TRUE) RETURNING *`,
      [name, body.sortOrder ?? 99],
    );
    return { floor: rows[0] };
  }

  @Put('admin/floors/:id')
  async adminUpdateFloor(
    @Headers('authorization') authHeader: string,
    @Param('id') id: string,
    @Body() body: { name?: string; sortOrder?: number; isActive?: boolean },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const { rows } = await pool.query(
      `UPDATE floors
          SET name = COALESCE($2, name),
              sort_order = COALESCE($3, sort_order),
              is_active = COALESCE($4, is_active),
              updated_at = NOW()
        WHERE id = $1 RETURNING *`,
      [id, body.name ?? null, body.sortOrder ?? null, typeof body.isActive === 'boolean' ? body.isActive : null],
    );
    return { floor: rows[0] };
  }

  @Post('admin/areas')
  async adminCreateArea(
    @Headers('authorization') authHeader: string,
    @Body() body: { floorId: string; name: string; sortOrder?: number },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const { rows } = await pool.query(
      `INSERT INTO areas (floor_id, name, sort_order, is_active) VALUES ($1, $2, $3, TRUE) RETURNING *`,
      [body.floorId, (body.name || '').trim(), body.sortOrder ?? 10],
    );
    return { area: rows[0] };
  }

  @Put('admin/areas/:id')
  async adminUpdateArea(
    @Headers('authorization') authHeader: string,
    @Param('id') id: string,
    @Body() body: { name?: string; isActive?: boolean },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const { rows } = await pool.query(
      `UPDATE areas SET name = COALESCE($2, name), is_active = COALESCE($3, is_active), updated_at = NOW()
        WHERE id = $1 RETURNING *`,
      [id, body.name ?? null, typeof body.isActive === 'boolean' ? body.isActive : null],
    );
    return { area: rows[0] };
  }

  @Post('admin/locations')
  async adminCreateLocation(
    @Headers('authorization') authHeader: string,
    @Body() body: { floorId: string; areaId: string; name: string; sortOrder?: number },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const { rows } = await pool.query(
      `INSERT INTO locations (floor_id, area_id, name, sort_order, is_active) VALUES ($1, $2, $3, $4, TRUE) RETURNING *`,
      [body.floorId, body.areaId, (body.name || '').trim(), body.sortOrder ?? 10],
    );
    return { location: rows[0] };
  }

  @Put('admin/locations/:id')
  async adminUpdateLocation(
    @Headers('authorization') authHeader: string,
    @Param('id') id: string,
    @Body() body: { name?: string; isActive?: boolean },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const { rows } = await pool.query(
      `UPDATE locations SET name = COALESCE($2, name), is_active = COALESCE($3, is_active), updated_at = NOW()
        WHERE id = $1 RETURNING *`,
      [id, body.name ?? null, typeof body.isActive === 'boolean' ? body.isActive : null],
    );
    return { location: rows[0] };
  }

  @Post('admin/categories')
  async adminCreateCategory(
    @Headers('authorization') authHeader: string,
    @Body() body: { name: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const { rows } = await pool.query(
      `INSERT INTO complaint_categories (name, is_active) VALUES ($1, TRUE) RETURNING *`,
      [(body.name || '').trim()],
    );
    return { category: rows[0] };
  }

  // ============================================================
  // PART 1 (ADDITIONAL): FLOOR STAFF DETAILS (Supervisor Read-Only) & ADMIN FLOOR STAFF ASSIGNMENT
  // ============================================================
  @Get('supervisor/floor-staff')
  async getFloorStaffDetails(
    @Headers('authorization') authHeader: string,
    @Query('floorId') floorId?: string,
    @Query('companyId') companyId?: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['SUPERVISOR', 'ADMIN']);
    const scopedCompanyId = claims.isSuperAdmin && !companyId ? null : assertTenantScope(claims, companyId);

    const [floorsRes, areasRes, assignRes, shiftsRes, alertsRes] = await Promise.all([
      pool.query(`SELECT * FROM floors WHERE is_active = TRUE ORDER BY sort_order ASC, name ASC`),
      pool.query(
        floorId
          ? `SELECT * FROM areas WHERE is_active = TRUE AND floor_id = $1 ORDER BY sort_order ASC`
          : `SELECT * FROM areas WHERE is_active = TRUE ORDER BY sort_order ASC`,
        floorId ? [floorId] : [],
      ),
      pool.query(
        `SELECT sfa.*, e.contact_number, e.is_active AS account_active, e.movement_monitoring_enabled
           FROM staff_floor_assignments sfa
           JOIN employees e ON e.id = sfa.employee_id
          WHERE sfa.is_active = TRUE
            AND ($1::text IS NULL OR e.company_id = $1)`,
        [scopedCompanyId],
      ),
      pool.query(
        `SELECT DISTINCT ON (s.employee_id) s.*
           FROM shifts s
           JOIN employees e ON e.id = s.employee_id
          WHERE ($1::text IS NULL OR e.company_id = $1)
          ORDER BY s.employee_id, s.server_login_at DESC`,
        [scopedCompanyId],
      ),
      pool.query(
        `SELECT DISTINCT ON (ma.employee_id) ma.*
           FROM movement_alerts ma
           JOIN employees e ON e.id = ma.employee_id
          WHERE ($1::text IS NULL OR e.company_id = $1)
          ORDER BY ma.employee_id, ma.alert_created_at DESC`,
        [scopedCompanyId],
      ),
    ]);

    const shiftByEmp = new Map(shiftsRes.rows.map((s) => [String(s.employee_id), s]));
    const alertByEmp = new Map(alertsRes.rows.map((a) => [String(a.employee_id), a]));

    const floors = floorsRes.rows.map((fl) => {
      const floorAreas = areasRes.rows
        .filter((ar) => ar.floor_id === fl.id)
        .map((ar) => {
          const staff = assignRes.rows
            .filter((as) => as.floor_id === fl.id && (as.area_id === ar.id || as.area_name === ar.name))
            .map((as) => {
              const latestShift = shiftByEmp.get(String(as.employee_id));
              const isWorking = latestShift?.status === 'ACTIVE';
              const shiftStatusLabel = !as.account_active
                ? 'Inactive'
                : isWorking
                  ? 'Working'
                  : latestShift?.status === 'COMPLETED'
                    ? 'Shift Completed'
                    : 'Shift Not Started';
              const workingSeconds =
                isWorking && latestShift?.server_login_at
                  ? Math.max(0, Math.floor((Date.now() - new Date(latestShift.server_login_at).getTime()) / 1000))
                  : 0;
              const latestAlert = alertByEmp.get(String(as.employee_id));
              return {
                employeeId: as.employee_id,
                employeeCode: as.employee_code,
                fullName: as.employee_name,
                phoneNumber: as.contact_number,
                floorName: fl.name,
                areaName: ar.name,
                accountActive: as.account_active,
                shiftStatus: shiftStatusLabel,
                shiftLoginAt: isWorking ? latestShift.server_login_at : null,
                workingDurationSeconds: workingSeconds,
                movementStatus: latestAlert?.status || (isWorking ? 'MONITORING' : 'STOPPED'),
              };
            });
          return { areaId: ar.id, areaName: ar.name, staff };
        });

      const uniqueAssignedIds = new Set<string>();
      const uniqueActiveIds = new Set<string>();
      for (const ar of floorAreas) {
        for (const member of ar.staff) {
          uniqueAssignedIds.add(String(member.employeeId));
          if (member.shiftStatus === 'Working') {
            uniqueActiveIds.add(String(member.employeeId));
          }
        }
      }
      const totalAssignedCount = uniqueAssignedIds.size;
      const activeStaffCount = uniqueActiveIds.size;
      const summaryLabel = `${activeStaffCount}/${totalAssignedCount} Active Staff`;

      return {
        floorId: fl.id,
        floorName: fl.name,
        sortOrder: fl.sort_order,
        totalAssignedCount,
        activeStaffCount,
        summaryLabel,
        areas: floorAreas,
      };
    });

    return { floors, serverTimestampMs: Date.now() };
  }

  @Get('admin/floor-assignments')
  async adminListFloorAssignments(@Headers('authorization') authHeader: string) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const [activeRes, historyRes] = await Promise.all([
      pool.query(
        `SELECT sfa.*,
                e.is_active AS account_active,
                ls.status AS latest_shift_status,
                ls.server_login_at AS latest_shift_login_at,
                CASE
                  WHEN e.is_active = FALSE THEN 'Inactive'
                  WHEN ls.status = 'ACTIVE' THEN 'Working'
                  WHEN ls.status = 'COMPLETED' AND ls.server_login_at::date = CURRENT_DATE THEN 'Shift Completed'
                  ELSE 'Shift Not Started'
                END AS working_status
           FROM staff_floor_assignments sfa
           JOIN employees e ON e.id = sfa.employee_id
           LEFT JOIN LATERAL (
             SELECT status, server_login_at
               FROM shifts
              WHERE employee_id = sfa.employee_id
              ORDER BY server_login_at DESC
              LIMIT 1
           ) ls ON TRUE
          WHERE sfa.is_active = TRUE
          ORDER BY sfa.floor_name, sfa.area_name, sfa.employee_name`,
      ),
      pool.query(`SELECT * FROM assignment_history ORDER BY changed_at DESC LIMIT 200`),
    ]);
    return { assignments: activeRes.rows, history: historyRes.rows };
  }

  @Post('admin/floor-assignments')
  async adminAssignStaffToFloorArea(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      employeeId: string;
      floorId: string;
      areaId: string;
      replaceExisting?: boolean;
      reason?: string;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);

    const [empRes, floorRes, areaRes] = await Promise.all([
      pool.query(`SELECT * FROM employees WHERE id = $1 LIMIT 1`, [body.employeeId]),
      pool.query(`SELECT * FROM floors WHERE id = $1 LIMIT 1`, [body.floorId]),
      pool.query(`SELECT * FROM areas WHERE id = $1 LIMIT 1`, [body.areaId]),
    ]);
    const emp = empRes.rows[0];
    const floor = floorRes.rows[0];
    const area = areaRes.rows[0];
    if (!emp || !floor || !area) {
      throw new HttpException('Staff, floor, or area not found.', HttpStatus.NOT_FOUND);
    }

    const prevRes = await pool.query(
      `SELECT floor_name, area_name FROM staff_floor_assignments WHERE employee_id = $1 AND is_active = TRUE ORDER BY assigned_at DESC LIMIT 1`,
      [emp.id],
    );
    const prev = prevRes.rows[0];

    if (body.replaceExisting !== false) {
      await pool.query(`UPDATE staff_floor_assignments SET is_active = FALSE WHERE employee_id = $1 AND is_active = TRUE`, [
        emp.id,
      ]);
    } else {
      await pool.query(
        `UPDATE staff_floor_assignments SET is_active = FALSE WHERE employee_id = $1 AND floor_id = $2 AND area_id = $3 AND is_active = TRUE`,
        [emp.id, floor.id, area.id],
      );
    }

    const inserted = await pool.query(
      `INSERT INTO staff_floor_assignments
        (employee_id, employee_code, employee_name, floor_id, floor_name, area_id, area_name, assigned_by_code, is_active)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,TRUE) RETURNING *`,
      [emp.id, emp.employee_code, emp.full_name, floor.id, floor.name, area.id, area.name, claims.code],
    );

    await pool.query(
      `UPDATE employees SET assigned_floor_id = $2, assigned_floor_name = $3, assigned_area_name = $4 WHERE id = $1`,
      [emp.id, floor.id, floor.name, area.name],
    );
    await pool.query(
      `UPDATE shifts SET floor_id = $2, floor_name = $3, area_name = $4 WHERE employee_id = $1 AND status = 'ACTIVE'`,
      [emp.id, floor.id, floor.name, area.name],
    );
    await pool.query(
      `INSERT INTO assignment_history
        (employee_id, employee_code, employee_name, previous_floor_name, previous_area_name,
         new_floor_name, new_area_name, changed_by_code, reason)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9)`,
      [
        emp.id,
        emp.employee_code,
        emp.full_name,
        prev?.floor_name ?? null,
        prev?.area_name ?? null,
        floor.name,
        area.name,
        claims.code,
        body.reason || 'Admin floor-area assignment update',
      ],
    );

    return { assignment: inserted.rows[0] };
  }

  @Delete('admin/floor-assignments/:id')
  async adminRemoveFloorAssignment(
    @Headers('authorization') authHeader: string,
    @Param('id') id: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const existing = await pool.query(`SELECT * FROM staff_floor_assignments WHERE id = $1 LIMIT 1`, [id]);
    const rec = existing.rows[0];
    if (!rec) throw new HttpException('Assignment not found.', HttpStatus.NOT_FOUND);
    await pool.query(`UPDATE staff_floor_assignments SET is_active = FALSE WHERE id = $1`, [id]);
    await pool.query(
      `INSERT INTO assignment_history
        (employee_id, employee_code, employee_name, previous_floor_name, previous_area_name,
         new_floor_name, new_area_name, changed_by_code, reason)
       VALUES ($1,$2,$3,$4,$5,NULL,NULL,$6,'Removed from area assignment')`,
      [rec.employee_id, rec.employee_code, rec.employee_name, rec.floor_name, rec.area_name, claims.code],
    );
    return { removed: true };
  }

  // ============================================================
  // PARTS 5–11: FLOOR-WISE COMPLAINTS, ATOMIC CLAIM, 5M/15M SLA & MANDATORY PHOTO
  // ============================================================
  @Post('complaints')
  async submitComplaint(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      floorId?: string;
      floorName: string;
      areaId?: string;
      areaName: string;
      locationId?: string;
      locationName: string;
      category: string;
      description: string;
      priority?: string;
      beforePhotoBase64?: string;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['SUPERVISOR', 'ADMIN']);

    const reporterRes = await pool.query(`SELECT * FROM employees WHERE id = $1 LIMIT 1`, [claims.sub]);
    const reporter = reporterRes.rows[0];
    if (!reporter) throw new HttpException('Reporter account not found.', HttpStatus.UNAUTHORIZED);

    let beforePhotoUrl: string | null = null;
    if (body.beforePhotoBase64) {
      beforePhotoUrl = saveValidatedBase64Photo(body.beforePhotoBase64, 'report').relativeUrl;
    }

    const seqRes = await pool.query(`SELECT nextval('complaint_ticket_seq') AS seq`);
    const complaintCode = `CMP-${String(seqRes.rows[0].seq).padStart(4, '0')}`;
    const priority = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].includes(body.priority || '')
      ? body.priority!
      : 'HIGH';

    const { rows } = await pool.query(
      `INSERT INTO complaints
        (complaint_code, floor_id, floor_name, area_id, area_name, location_id, location_name,
         category, description, priority, status, reported_by_id, reported_by_code, reported_by_name,
         submitted_at, start_deadline_at, before_photo_url)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,'SUBMITTED',$11,$12,$13,NOW(),NOW() + INTERVAL '5 minutes',$14)
       RETURNING *`,
      [
        complaintCode,
        body.floorId ?? null,
        body.floorName.trim(),
        body.areaId ?? null,
        body.areaName.trim(),
        body.locationId ?? null,
        body.locationName.trim(),
        body.category.trim(),
        body.description.trim(),
        priority,
        reporter.id,
        reporter.employee_code,
        reporter.full_name,
        beforePhotoUrl,
      ],
    );
    const complaint = rows[0];

    await pool.query(
      `INSERT INTO complaint_history (complaint_id, complaint_code, event_type, user_id, user_code, user_name, details)
       VALUES ($1, $2, 'COMPLAINT_SUBMITTED', $3, $4, $5, $6)`,
      [
        complaint.id,
        complaint.complaint_code,
        reporter.id,
        reporter.employee_code,
        reporter.full_name,
        `${complaint.floor_name} -> ${complaint.area_name} -> ${complaint.location_name}: ${complaint.description}`,
      ],
    );

    // Notify ONLY eligible active staff currently working an ACTIVE SHIFT on this exact floor!
    const eligibleStaffRes = await pool.query(
      `SELECT DISTINCT e.id, e.employee_code
         FROM employees e
         JOIN shifts s ON s.employee_id = e.id AND s.status = 'ACTIVE'
        WHERE e.is_active = TRUE
          AND e.role = 'EMPLOYEE'
          AND UPPER(s.floor_name) = UPPER($1)`,
      [complaint.floor_name],
    );
    const eligibleIds = eligibleStaffRes.rows.map((r) => String(r.id));
    const title = `NEW COMPLAINT! ${complaint.floor_name} – ${complaint.location_name} ${complaint.area_name}`;
    const bodyText = `${complaint.category}: ${complaint.description} (${complaint.complaint_code}). Work must start within 5 minutes.`;

    for (const empId of eligibleIds) {
      await pool.query(
        `INSERT INTO notifications (recipient_id, recipient_role, complaint_id, title, body, sound_enabled, delivery_status)
         VALUES ($1, 'EMPLOYEE', $2, $3, $4, TRUE, 'SENT')`,
        [empId, complaint.id, title, bodyText],
      );
    }

    if (eligibleIds.length > 0) {
      const tokenRes = await pool.query(
        `SELECT push_token FROM device_tokens WHERE employee_id = ANY($1::uuid[]) AND is_valid = TRUE`,
        [eligibleIds],
      );
      await dispatchFcmPush(
        tokenRes.rows.map((r) => String(r.push_token)),
        title,
        bodyText,
        { complaintId: String(complaint.id), complaintCode: complaint.complaint_code },
      );
      await pool.query(
        `INSERT INTO complaint_history (complaint_id, complaint_code, event_type, user_code, user_name, details)
         VALUES ($1, $2, 'NOTIFICATION_SENT', 'SYSTEM', 'Push Dispatcher', $3)`,
        [complaint.id, complaint.complaint_code, `Notified ${eligibleIds.length} active staff on ${complaint.floor_name}.`],
      );
    }

    return { complaint, notifiedStaffCount: eligibleIds.length };
  }

  @Get('complaints')
  async listAuthorizedComplaints(
    @Headers('authorization') authHeader: string,
    @Query('floor') floor?: string,
    @Query('status') status?: string,
    @Query('search') search?: string,
  ) {
    const claims = verifyBearerToken(authHeader);

    if (claims.role === 'ADMIN') {
      const { rows } = await pool.query(
        `SELECT * FROM complaints
          WHERE ($1::text IS NULL OR UPPER(floor_name) = UPPER($1))
            AND ($2::text IS NULL OR status = $2)
            AND ($3::text IS NULL OR complaint_code ILIKE '%' || $3 || '%' OR description ILIKE '%' || $3 || '%')
          ORDER BY submitted_at DESC LIMIT 300`,
        [floor || null, status || null, search || null],
      );
      return { complaints: rows, serverTimestampMs: Date.now() };
    }

    if (claims.role === 'SUPERVISOR') {
      const { rows } = await pool.query(
        `SELECT * FROM complaints
          WHERE reported_by_id = $1
          ORDER BY submitted_at DESC LIMIT 200`,
        [claims.sub],
      );
      return { complaints: rows, serverTimestampMs: Date.now() };
    }

    // STRICT STAFF FLOOR-LEVEL AUTHORIZATION: active account + active shift + exact floor match!
    const activeShiftRes = await pool.query(
      `SELECT s.floor_name FROM shifts s
         JOIN employees e ON e.id = s.employee_id
        WHERE s.employee_id = $1 AND s.status = 'ACTIVE' AND e.is_active = TRUE
        ORDER BY s.server_login_at DESC LIMIT 1`,
      [claims.sub],
    );
    const activeFloor = activeShiftRes.rows[0]?.floor_name;
    if (!activeFloor) {
      return { complaints: [], activeFloor: null, serverTimestampMs: Date.now() };
    }

    const { rows } = await pool.query(
      `SELECT * FROM complaints
        WHERE UPPER(floor_name) = UPPER($1)
        ORDER BY submitted_at DESC LIMIT 150`,
      [activeFloor],
    );
    return { complaints: rows, activeFloor, serverTimestampMs: Date.now() };
  }

  @Get('complaints/:id')
  async getComplaintDetails(
    @Headers('authorization') authHeader: string,
    @Param('id') id: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    const compRes = await pool.query(`SELECT * FROM complaints WHERE id = $1 LIMIT 1`, [id]);
    const complaint = compRes.rows[0];
    if (!complaint) throw new HttpException('Complaint not found.', HttpStatus.NOT_FOUND);

    // Enforce floor & role access control on backend API
    if (claims.role === 'EMPLOYEE') {
      const shiftRes = await pool.query(
        `SELECT floor_name FROM shifts WHERE employee_id = $1 AND status = 'ACTIVE' LIMIT 1`,
        [claims.sub],
      );
      const staffFloor = shiftRes.rows[0]?.floor_name;
      if (!staffFloor || staffFloor.toUpperCase() !== String(complaint.floor_name).toUpperCase()) {
        throw new HttpException('Access denied: Complaint belongs to another floor.', HttpStatus.FORBIDDEN);
      }
    } else if (claims.role === 'SUPERVISOR' && complaint.reported_by_id !== claims.sub) {
      throw new HttpException('Access denied: You can only view complaints you submitted.', HttpStatus.FORBIDDEN);
    }

    const [historyRes, photosRes] = await Promise.all([
      pool.query(`SELECT * FROM complaint_history WHERE complaint_id = $1 ORDER BY created_at ASC`, [id]),
      pool.query(`SELECT * FROM complaint_photos WHERE complaint_id = $1 ORDER BY uploaded_at ASC`, [id]),
    ]);
    return {
      complaint,
      history: historyRes.rows,
      photos: photosRes.rows,
      serverTimestampMs: Date.now(),
    };
  }

  // ATOMIC COMPLAINT CLAIM (WORK IN PROGRESS) — Prevents two staff claiming simultaneously!
  @Post('complaints/:id/claim')
  async claimAndStartComplaint(
    @Headers('authorization') authHeader: string,
    @Param('id') id: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['EMPLOYEE']);

    const client = await pool.connect();
    try {
      await client.query('BEGIN');

      const staffRes = await client.query(
        `SELECT e.id, e.employee_code, e.full_name, e.is_active, s.floor_name
           FROM employees e
           JOIN shifts s ON s.employee_id = e.id AND s.status = 'ACTIVE'
          WHERE e.id = $1 LIMIT 1`,
        [claims.sub],
      );
      const staff = staffRes.rows[0];
      if (!staff || !staff.is_active) {
        throw new HttpException('Active account and active shift required to claim work.', HttpStatus.FORBIDDEN);
      }

      // Row-level lock FOR UPDATE prevents race condition between simultaneous staff clicks
      const compRes = await client.query(`SELECT * FROM complaints WHERE id = $1 FOR UPDATE`, [id]);
      const complaint = compRes.rows[0];
      if (!complaint) throw new HttpException('Complaint not found.', HttpStatus.NOT_FOUND);

      if (String(complaint.floor_name).toUpperCase() !== String(staff.floor_name).toUpperCase()) {
        throw new HttpException('Forbidden: You are not working on this complaint floor.', HttpStatus.FORBIDDEN);
      }
      if (complaint.assigned_staff_id && complaint.assigned_staff_id !== staff.id) {
        throw new HttpException(
          `Already claimed by ${complaint.assigned_staff_name} (${complaint.assigned_staff_code}).`,
          HttpStatus.CONFLICT,
        );
      }
      if (complaint.status === 'RESOLVED' || complaint.status === 'REJECTED') {
        throw new HttpException('Complaint is already closed.', HttpStatus.BAD_REQUEST);
      }

      const updated = await client.query(
        `UPDATE complaints
            SET status = 'IN_PROGRESS',
                assigned_staff_id = $2,
                assigned_staff_code = $3,
                assigned_staff_name = $4,
                work_started_at = COALESCE(work_started_at, NOW()),
                completion_deadline_at = COALESCE(completion_deadline_at, NOW() + INTERVAL '15 minutes'),
                response_time_seconds = COALESCE(response_time_seconds, EXTRACT(EPOCH FROM (NOW() - submitted_at))::int),
                updated_at = NOW()
          WHERE id = $1
        RETURNING *`,
        [id, staff.id, staff.employee_code, staff.full_name],
      );

      await client.query(
        `INSERT INTO complaint_assignments
          (complaint_id, assigned_staff_id, assigned_staff_code, assigned_staff_name, assigned_by_code, assignment_type)
         VALUES ($1, $2, $3, $4, $3, 'CLAIM')`,
        [id, staff.id, staff.employee_code, staff.full_name],
      );
      await client.query(
        `INSERT INTO complaint_history (complaint_id, complaint_code, event_type, user_id, user_code, user_name, details)
         VALUES ($1, $2, 'WORK_STARTED', $3, $4, $5, 'Staff claimed complaint and started work (15-minute completion countdown active).')`,
        [id, complaint.complaint_code, staff.id, staff.employee_code, staff.full_name],
      );

      await client.query('COMMIT');
      return { complaint: updated.rows[0], serverTimestampMs: Date.now() };
    } catch (err) {
      await client.query('ROLLBACK');
      throw err;
    } finally {
      client.release();
    }
  }

  // MANDATORY COMPLETION PHOTO UPLOAD
  @Post('complaints/:id/photos')
  async uploadCompletionPhoto(
    @Headers('authorization') authHeader: string,
    @Param('id') id: string,
    @Body() body: { photoBase64: string; photoType?: 'REPORT' | 'COMPLETION' },
  ) {
    const claims = verifyBearerToken(authHeader);
    const compRes = await pool.query(`SELECT * FROM complaints WHERE id = $1 LIMIT 1`, [id]);
    const complaint = compRes.rows[0];
    if (!complaint) throw new HttpException('Complaint not found.', HttpStatus.NOT_FOUND);

    if (claims.role === 'EMPLOYEE' && complaint.assigned_staff_id !== claims.sub) {
      throw new HttpException('Only the assigned staff member may upload completion photos.', HttpStatus.FORBIDDEN);
    }

    const photoType = body.photoType === 'REPORT' ? 'REPORT' : 'COMPLETION';
    const saved = saveValidatedBase64Photo(body.photoBase64, photoType === 'REPORT' ? 'report' : 'completion');

    const inserted = await pool.query(
      `INSERT INTO complaint_photos (complaint_id, photo_type, file_name, file_path, mime_type, byte_size, uploaded_by_id, uploaded_by_code)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8) RETURNING *`,
      [id, photoType, saved.fileName, saved.relativeUrl, saved.mimeType, saved.byteSize, claims.sub, claims.code],
    );

    if (photoType === 'COMPLETION') {
      await pool.query(`UPDATE complaints SET completion_photo_url = $2, updated_at = NOW() WHERE id = $1`, [
        id,
        saved.relativeUrl,
      ]);
      await pool.query(
        `INSERT INTO complaint_history (complaint_id, complaint_code, event_type, user_id, user_code, user_name, details)
         VALUES ($1, $2, 'COMPLETION_PHOTO_UPLOADED', $3, $4, $4, $5)`,
        [id, complaint.complaint_code, claims.sub, claims.code, `Uploaded verified photo ${saved.fileName}`],
      );
    }

    return { photo: inserted.rows[0] };
  }

  // COMPLETE WORK / CLOSE COMPLAINT — Strictly blocked without uploaded completion photo!
  @Post('complaints/:id/complete')
  async completeComplaint(
    @Headers('authorization') authHeader: string,
    @Param('id') id: string,
    @Body() body: { remarks?: string; completionPhotoBase64?: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    const compRes = await pool.query(`SELECT * FROM complaints WHERE id = $1 LIMIT 1`, [id]);
    const complaint = compRes.rows[0];
    if (!complaint) throw new HttpException('Complaint not found.', HttpStatus.NOT_FOUND);

    if (claims.role === 'EMPLOYEE' && complaint.assigned_staff_id !== claims.sub) {
      throw new HttpException('You cannot resolve another staff member’s complaint.', HttpStatus.FORBIDDEN);
    }

    let photoUrl: string | null = complaint.completion_photo_url;
    if (body.completionPhotoBase64) {
      const saved = saveValidatedBase64Photo(body.completionPhotoBase64, 'completion');
      photoUrl = saved.relativeUrl;
      await pool.query(
        `INSERT INTO complaint_photos (complaint_id, photo_type, file_name, file_path, mime_type, byte_size, uploaded_by_id, uploaded_by_code)
         VALUES ($1, 'COMPLETION', $2, $3, $4, $5, $6, $7)`,
        [id, saved.fileName, saved.relativeUrl, saved.mimeType, saved.byteSize, claims.sub, claims.code],
      );
    }

    if (!photoUrl) {
      throw new HttpException(
        'Mandatory completion photo required: capture and upload a fresh completion photo before closing.',
        HttpStatus.BAD_REQUEST,
      );
    }

    const updated = await pool.query(
      `UPDATE complaints
          SET status = 'RESOLVED',
              completed_at = NOW(),
              completion_photo_url = $2,
              completion_remarks = $3,
              updated_at = NOW()
        WHERE id = $1 RETURNING *`,
      [id, photoUrl, (body.remarks || '').trim()],
    );

    await pool.query(
      `INSERT INTO complaint_history (complaint_id, complaint_code, event_type, user_id, user_code, user_name, details)
       VALUES ($1, $2, 'COMPLAINT_RESOLVED', $3, $4, $5, $6)`,
      [
        id,
        complaint.complaint_code,
        claims.sub,
        claims.code,
        complaint.assigned_staff_name || claims.code,
        `Resolved with verified photo. Remarks: ${(body.remarks || 'Completed').trim()}`,
      ],
    );

    // Notify reporting supervisor & admin
    await pool.query(
      `INSERT INTO notifications (recipient_id, recipient_role, complaint_id, title, body, sound_enabled, delivery_status)
       VALUES ($1, 'SUPERVISOR', $2, $3, $4, TRUE, 'SENT')`,
      [
        complaint.reported_by_id,
        id,
        `COMPLAINT RESOLVED • ${complaint.complaint_code}`,
        `${complaint.floor_name} – ${complaint.location_name} ${complaint.area_name} completed by ${complaint.assigned_staff_name || claims.code} with photo proof.`,
      ],
    );

    return { complaint: updated.rows[0], serverTimestampMs: Date.now() };
  }

  @Post('admin/complaints/:id/reassign')
  async adminReassignComplaint(
    @Headers('authorization') authHeader: string,
    @Param('id') id: string,
    @Body() body: { newStaffId: string; reason: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);

    const [compRes, staffRes] = await Promise.all([
      pool.query(`SELECT * FROM complaints WHERE id = $1 LIMIT 1`, [id]),
      pool.query(`SELECT * FROM employees WHERE id = $1 AND is_active = TRUE LIMIT 1`, [body.newStaffId]),
    ]);
    const complaint = compRes.rows[0];
    const staff = staffRes.rows[0];
    if (!complaint || !staff) throw new HttpException('Complaint or target staff not found.', HttpStatus.NOT_FOUND);

    const updated = await pool.query(
      `UPDATE complaints
          SET assigned_staff_id = $2,
              assigned_staff_code = $3,
              assigned_staff_name = $4,
              status = CASE WHEN status IN ('SUBMITTED','PENDING','START_TIME_OVERDUE') THEN 'ASSIGNED' ELSE status END,
              updated_at = NOW()
        WHERE id = $1 RETURNING *`,
      [id, staff.id, staff.employee_code, staff.full_name],
    );
    await pool.query(
      `INSERT INTO complaint_assignments
        (complaint_id, previous_staff_id, previous_staff_code, assigned_staff_id, assigned_staff_code,
         assigned_staff_name, assigned_by_code, assignment_type, reason)
       VALUES ($1,$2,$3,$4,$5,$6,$7,'ADMIN_REASSIGN',$8)`,
      [
        id,
        complaint.assigned_staff_id ?? null,
        complaint.assigned_staff_code ?? null,
        staff.id,
        staff.employee_code,
        staff.full_name,
        claims.code,
        body.reason || 'Admin reassignment',
      ],
    );
    await pool.query(
      `INSERT INTO complaint_history (complaint_id, complaint_code, event_type, user_id, user_code, user_name, details)
       VALUES ($1, $2, 'STAFF_REASSIGNED', $3, $4, 'Administrator', $5)`,
      [
        id,
        complaint.complaint_code,
        claims.sub,
        claims.code,
        `Reassigned from ${complaint.assigned_staff_code || 'Unassigned'} to ${staff.employee_code} (${staff.full_name}). Reason: ${body.reason || 'Operational coverage'}`,
      ],
    );
    return { complaint: updated.rows[0] };
  }

  @Put('admin/complaints/:id/status')
  async adminUpdateComplaintStatus(
    @Headers('authorization') authHeader: string,
    @Param('id') id: string,
    @Body() body: { status: string; remarks?: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const allowed = [
      'SUBMITTED', 'PENDING', 'ASSIGNED', 'IN_PROGRESS',
      'START_TIME_OVERDUE', 'COMPLETION_TIME_OVERDUE', 'ON_HOLD', 'RESOLVED', 'REJECTED',
    ];
    if (!allowed.includes(body.status)) {
      throw new HttpException('Invalid complaint status.', HttpStatus.BAD_REQUEST);
    }
    const { rows } = await pool.query(
      `UPDATE complaints SET status = $2, admin_remarks = COALESCE($3, admin_remarks), updated_at = NOW() WHERE id = $1 RETURNING *`,
      [id, body.status, body.remarks ?? null],
    );
    if (!rows[0]) throw new HttpException('Complaint not found.', HttpStatus.NOT_FOUND);
    await pool.query(
      `INSERT INTO complaint_history (complaint_id, complaint_code, event_type, user_id, user_code, user_name, details)
       VALUES ($1, $2, 'ADMIN_STATUS_CHANGED', $3, $4, 'Administrator', $5)`,
      [id, rows[0].complaint_code, claims.sub, claims.code, `Status -> ${body.status}. ${body.remarks || ''}`],
    );
    return { complaint: rows[0] };
  }

  // ============================================================
  // PART 2 (ADDITIONAL): STAFF MOVEMENT MONITORING & 15-MIN INACTIVITY ALERTS
  // ============================================================
  @Get('admin/movement/settings')
  async getMovementSettings(@Headers('authorization') authHeader: string) {
    verifyBearerToken(authHeader);
    const { rows } = await pool.query(`SELECT * FROM movement_monitoring_settings WHERE id = 'default' LIMIT 1`);
    return { settings: rows[0] };
  }

  @Put('admin/movement/settings')
  async updateMovementSettings(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      isEnabled?: boolean;
      inactivityThresholdMinutes?: number;
      locationToleranceMeters?: number;
      monitoringStartHour?: number;
      monitoringEndHour?: number;
      checkFrequencySeconds?: number;
      disabledFloors?: string[];
      disabledStaffCodes?: string[];
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const { rows } = await pool.query(
      `UPDATE movement_monitoring_settings
          SET is_enabled = COALESCE($1, is_enabled),
              inactivity_threshold_minutes = COALESCE($2, inactivity_threshold_minutes),
              location_tolerance_meters = COALESCE($3, location_tolerance_meters),
              monitoring_start_hour = COALESCE($4, monitoring_start_hour),
              monitoring_end_hour = COALESCE($5, monitoring_end_hour),
              check_frequency_seconds = COALESCE($6, check_frequency_seconds),
              disabled_floors = COALESCE($7, disabled_floors),
              disabled_staff_codes = COALESCE($8, disabled_staff_codes),
              updated_by_code = $9,
              updated_at = NOW()
        WHERE id = 'default' RETURNING *`,
      [
        typeof body.isEnabled === 'boolean' ? body.isEnabled : null,
        body.inactivityThresholdMinutes ?? null,
        body.locationToleranceMeters ?? null,
        body.monitoringStartHour ?? null,
        body.monitoringEndHour ?? null,
        body.checkFrequencySeconds ?? null,
        body.disabledFloors ?? null,
        body.disabledStaffCodes ?? null,
        claims.code,
      ],
    );
    return { settings: rows[0] };
  }

  @Post('movement/heartbeat')
  async recordMovementHeartbeat(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      movementDetected: boolean;
      dataAvailability: 'AVAILABLE' | 'UNAVAILABLE' | 'BATTERY_RESTRICTED';
      motionScore?: number;
      accuracyMeters?: number;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    const shiftRes = await pool.query(
      `SELECT * FROM shifts WHERE employee_id = $1 AND status = 'ACTIVE' ORDER BY server_login_at DESC LIMIT 1`,
      [claims.sub],
    );
    const shift = shiftRes.rows[0];
    if (!shift) {
      return { monitoringActive: false, status: 'SHIFT_INACTIVE' };
    }

    const prevEvent = (
      await pool.query(
        `SELECT last_movement_at FROM movement_events WHERE shift_id = $1 ORDER BY recorded_at DESC LIMIT 1`,
        [shift.id],
      )
    ).rows[0];

    const lastMoveAt =
      body.dataAvailability === 'AVAILABLE' && body.movementDetected
        ? new Date()
        : prevEvent?.last_movement_at
          ? new Date(prevEvent.last_movement_at)
          : new Date();

    await pool.query(
      `INSERT INTO movement_events
        (shift_id, employee_id, employee_code, floor_name, area_name, movement_detected,
         data_availability, motion_score, accuracy_meters, last_movement_at)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10)`,
      [
        shift.id,
        claims.sub,
        claims.code,
        shift.floor_name,
        shift.area_name,
        body.movementDetected,
        body.dataAvailability || 'AVAILABLE',
        body.motionScore ?? 0,
        body.accuracyMeters ?? null,
        lastMoveAt,
      ],
    );

    // If meaningful movement resumed, automatically transition any open alert to MOVEMENT_RESUMED!
    if (body.dataAvailability === 'AVAILABLE' && body.movementDetected) {
      const resumed = await pool.query(
        `UPDATE movement_alerts
            SET status = 'MOVEMENT_RESUMED', resolved_at = NOW(), updated_at = NOW()
          WHERE shift_id = $1 AND status IN ('MOVEMENT_ALERT', 'ACKNOWLEDGED')
        RETURNING id`,
        [shift.id],
      );
      for (const a of resumed.rows) {
        await pool.query(
          `INSERT INTO movement_alert_history (alert_id, event_type, actor_code, actor_name, details)
           VALUES ($1, 'MOVEMENT_RESUMED', $2, $3, 'Meaningful movement detected; inactivity timer reset.')`,
          [a.id, shift.employee_code, shift.employee_name],
        );
      }
    }

    return {
      monitoringActive: true,
      status: body.dataAvailability === 'AVAILABLE' ? 'MONITORING' : 'MONITORING_UNAVAILABLE',
      lastMovementAt: lastMoveAt.toISOString(),
    };
  }

  @Get('movement/alerts')
  async listMovementAlerts(
    @Headers('authorization') authHeader: string,
    @Query('floor') floor?: string,
    @Query('area') area?: string,
    @Query('staff') staffQuery?: string,
    @Query('date') date?: string,
    @Query('status') status?: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['SUPERVISOR', 'ADMIN']);
    const [alertsRes, settingsRes, activeShiftRes, summaryRes] = await Promise.all([
      pool.query(
        `SELECT * FROM movement_alerts
          WHERE ($1::text IS NULL OR UPPER(floor_name) = UPPER($1))
            AND ($2::text IS NULL OR status = $2)
            AND ($3::text IS NULL OR UPPER(area_name) = UPPER($3))
            AND ($4::text IS NULL OR employee_code ILIKE '%' || $4 || '%' OR employee_name ILIKE '%' || $4 || '%' OR alert_code ILIKE '%' || $4 || '%')
            AND ($5::text IS NULL OR TO_CHAR(alert_created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD') = $5)
          ORDER BY alert_created_at DESC LIMIT 200`,
        [floor || null, status || null, area || null, staffQuery || null, date || null],
      ),
      pool.query(`SELECT * FROM movement_monitoring_settings WHERE id = 'default' LIMIT 1`),
      pool.query(
        `SELECT s.floor_name, s.employee_code
           FROM shifts s
           JOIN employees e ON e.id = s.employee_id
          WHERE s.status = 'ACTIVE' AND e.is_active = TRUE AND e.role = 'EMPLOYEE'`,
      ),
      pool.query(
        `SELECT
           COUNT(*)::int AS total_alerts,
           COUNT(*) FILTER (WHERE status = 'ACKNOWLEDGED')::int AS acknowledged_alerts,
           COUNT(*) FILTER (WHERE status IN ('MOVEMENT_ALERT','ACKNOWLEDGED','ESCALATED'))::int AS unresolved_alerts,
           COUNT(*) FILTER (WHERE status = 'MOVEMENT_RESUMED')::int AS movement_resumed_alerts,
           COUNT(*) FILTER (WHERE status = 'MONITORING_UNAVAILABLE' OR data_availability <> 'AVAILABLE')::int AS monitoring_unavailable_count,
           COUNT(*) FILTER (WHERE status = 'ESCALATED')::int AS escalated_alerts
         FROM movement_alerts`,
      ),
    ]);

    const cfg = settingsRes.rows[0];
    const disabledFloors = new Set<string>((cfg?.disabled_floors || []).map((f: string) => f.toUpperCase()));
    const disabledStaff = new Set<string>((cfg?.disabled_staff_codes || []).map((c: string) => c.toUpperCase()));
    const activeMonitoringStaff =
      cfg && cfg.is_enabled === false
        ? 0
        : activeShiftRes.rows.filter(
            (r) =>
              !disabledFloors.has(String(r.floor_name || '').toUpperCase()) &&
              !disabledStaff.has(String(r.employee_code || '').toUpperCase()),
          ).length;

    const sRow = summaryRes.rows[0] || {};
    return {
      alerts: alertsRes.rows,
      summary: {
        activeMonitoringStaff,
        totalAlerts: sRow.total_alerts || 0,
        acknowledgedAlerts: sRow.acknowledged_alerts || 0,
        unresolvedAlerts: sRow.unresolved_alerts || 0,
        movementResumedAlerts: sRow.movement_resumed_alerts || 0,
        monitoringUnavailableCount: sRow.monitoring_unavailable_count || 0,
        escalatedAlerts: sRow.escalated_alerts || 0,
      },
      serverTimestampMs: Date.now(),
    };
  }

  @Post('movement/alerts/:id/action')
  async handleMovementAlertAction(
    @Headers('authorization') authHeader: string,
    @Param('id') id: string,
    @Body() body: { action: 'ACKNOWLEDGE' | 'CHECKED' | 'ESCALATE'; remarks?: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['SUPERVISOR', 'ADMIN']);

    if (!['ACKNOWLEDGE', 'CHECKED', 'ESCALATE'].includes(body.action)) {
      throw new HttpException('Invalid movement alert action.', HttpStatus.BAD_REQUEST);
    }
    const nextStatus =
      body.action === 'ACKNOWLEDGE'
        ? 'ACKNOWLEDGED'
        : body.action === 'CHECKED'
          ? 'CHECKED'
          : 'ESCALATED';

    const { rows } = await pool.query(
      `UPDATE movement_alerts
          SET status = $2,
              acknowledged_by_code = COALESCE(acknowledged_by_code, $3),
              acknowledged_at = COALESCE(acknowledged_at, NOW()),
              remarks = CASE WHEN $4 <> '' THEN $4 ELSE remarks END,
              escalated_at = CASE WHEN $2 = 'ESCALATED' THEN NOW() ELSE escalated_at END,
              resolved_at = CASE WHEN $2 = 'CHECKED' THEN NOW() ELSE resolved_at END,
              updated_at = NOW()
        WHERE id = $1 RETURNING *`,
      [id, nextStatus, claims.code, (body.remarks || '').trim()],
    );
    if (!rows[0]) throw new HttpException('Alert not found.', HttpStatus.NOT_FOUND);

    await pool.query(
      `INSERT INTO movement_alert_history (alert_id, event_type, actor_code, actor_name, details)
       VALUES ($1, $2, $3, $3, $4)`,
      [id, `ALERT_${nextStatus}`, claims.code, (body.remarks || `Marked ${nextStatus}`).trim()],
    );
    return { alert: rows[0] };
  }

  // ============================================================
  // PART 12.1: ADMIN DASHBOARD SUMMARY & REPORTS & PHOTO SERVING
  // ============================================================
  @Get('admin/dashboard/summary')
  async adminDashboardSummary(
    @Headers('authorization') authHeader: string,
    @Query('companyId') companyId?: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    const scopedCompanyId = claims.isSuperAdmin && !companyId ? null : assertTenantScope(claims, companyId);

    const [empStats, shiftStats, compStats, unlockStats, moveStats] = await Promise.all([
      pool.query(
        `SELECT
           COUNT(*) FILTER (WHERE role = 'EMPLOYEE')::int AS total_employees,
           COUNT(*) FILTER (WHERE role = 'SUPERVISOR')::int AS total_supervisors,
           COUNT(*) FILTER (WHERE role = 'EMPLOYEE' AND is_active = TRUE)::int AS active_staff
         FROM employees
         WHERE ($1::text IS NULL OR company_id = $1)`,
        [scopedCompanyId],
      ),
      pool.query(
        `SELECT
           COUNT(*) FILTER (WHERE s.status = 'ACTIVE')::int AS active_shifts,
           COUNT(*) FILTER (WHERE s.status = 'COMPLETED')::int AS completed_shifts
         FROM shifts s
         JOIN employees e ON e.id = s.employee_id
         WHERE ($1::text IS NULL OR e.company_id = $1)`,
        [scopedCompanyId],
      ),
      pool.query(
        `SELECT
           COUNT(*)::int AS total_complaints,
           COUNT(*) FILTER (WHERE c.status = 'SUBMITTED')::int AS new_complaints,
           COUNT(*) FILTER (WHERE c.status IN ('PENDING','ASSIGNED'))::int AS pending_complaints,
           COUNT(*) FILTER (WHERE c.status = 'IN_PROGRESS')::int AS in_progress_complaints,
           COUNT(*) FILTER (WHERE c.status = 'RESOLVED')::int AS resolved_complaints,
           COUNT(*) FILTER (WHERE c.status = 'START_TIME_OVERDUE')::int AS start_overdue_complaints,
           COUNT(*) FILTER (WHERE c.status = 'COMPLETION_TIME_OVERDUE')::int AS completion_overdue_complaints
         FROM complaints c
         LEFT JOIN employees e ON e.id = c.reported_by_id
         WHERE ($1::text IS NULL OR COALESCE(c.company_id, e.company_id) = $1)`,
        [scopedCompanyId],
      ),
      pool.query(
        `SELECT COUNT(*)::int AS emergency_unlocks
           FROM emergency_unlocks eu
           JOIN shifts s ON s.id = eu.shift_id
           JOIN employees e ON e.id = s.employee_id
          WHERE ($1::text IS NULL OR e.company_id = $1)`,
        [scopedCompanyId],
      ),
      pool.query(
        `SELECT
           COUNT(*)::int AS total_movement_alerts,
           COUNT(*) FILTER (WHERE ma.status = 'ACKNOWLEDGED')::int AS acknowledged_alerts,
           COUNT(*) FILTER (WHERE ma.status IN ('MOVEMENT_ALERT','ACKNOWLEDGED','ESCALATED'))::int AS unresolved_alerts,
           COUNT(*) FILTER (WHERE ma.status = 'MOVEMENT_RESUMED')::int AS movement_resumed_alerts,
           COUNT(*) FILTER (WHERE ma.status = 'ESCALATED')::int AS escalated_alerts
         FROM movement_alerts ma
         JOIN employees e ON e.id = ma.employee_id
         WHERE ($1::text IS NULL OR COALESCE(ma.company_id, e.company_id) = $1)`,
        [scopedCompanyId],
      ),
    ]);

    return {
      ...empStats.rows[0],
      ...shiftStats.rows[0],
      ...compStats.rows[0],
      ...unlockStats.rows[0],
      ...moveStats.rows[0],
      serverTimestampMs: Date.now(),
    };
  }

  @Get('uploads/:fileName')
  async serveConfinedUpload(
    @Param('fileName') fileName: string,
    @Headers('authorization') authHeader: string | undefined,
    @Res() res: Response,
  ) {
    const resolved = resolveConfinedUploadPath(fileName);
    const registryRes = await pool
      .query(
        `SELECT company_id, is_public FROM upload_file_registry WHERE file_name = $1 LIMIT 1`,
        [fileName],
      )
      .catch(() => ({ rows: [] as Array<{ company_id?: string; is_public?: boolean }> }));
    const meta = registryRes.rows[0];

    const isPublicLogo = Boolean(meta?.is_public) || fileName.startsWith('logo_');
    if (!isPublicLogo) {
      const claims = verifyBearerToken(authHeader);
      if (meta?.company_id && !claims.isSuperAdmin && claims.companyId !== meta.company_id) {
        throw new HttpException(
          'Forbidden: cross-company photo access is strictly prohibited.',
          HttpStatus.FORBIDDEN,
        );
      }
      res.setHeader('Cache-Control', 'private, max-age=300');
    } else {
      res.setHeader('Cache-Control', 'public, max-age=3600');
    }

    if (!fs.existsSync(resolved)) {
      throw new HttpException('Photo not found.', HttpStatus.NOT_FOUND);
    }
    res.sendFile(resolved);
  }
}
