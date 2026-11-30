import {
  Body,
  Controller,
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
import { requireRoles, verifyBearerToken } from './security.util';

const pool = new Pool({
  connectionString: process.env.DATABASE_URL,
});

const MASTER_HEADERS = [
  'Employee ID',
  'Employee Name',
  'Mobile Number',
  'Designation',
  'Department',
  'Company/Site',
  'Building',
  'Floor',
  'Assigned Supervisor',
  'Employment Status',
];

const FEEDBACK_STATUSES = ['OPEN', 'IN_REVIEW', 'PLANNED', 'IN_PROGRESS', 'COMPLETED', 'DECLINED'];
const FEEDBACK_PRIORITIES = ['LOW', 'MEDIUM', 'HIGH', 'URGENT'];

interface MasterStaffRowInput {
  employeeCode: string;
  employeeName: string;
  mobileNumber: string;
  designation: string;
  department: string;
  companySite: string;
  building: string;
  floor: string;
  assignedSupervisor: string;
  employmentStatus: string;
}

function neutralizeSpreadsheetCell(value: unknown): string {
  const s = String(value ?? '').replace(/\r?\n/g, ' ').trim();
  const safe = /^[=+\-@\t\r]/.test(s) ? `'${s}` : s;
  return `"${safe.replace(/"/g, '""')}"`;
}

function normalizeDigits(phone: string): string {
  return (phone || '').replace(/\D/g, '');
}

function extractSupervisorCode(label: string): string {
  const match = (label || '').match(/\b(SUP[-_ ]?\d+|EMP[-_ ]?\d+|KV[-_ ]?\d+)\b/i);
  return match ? match[1].replace(/\s+/g, '').toUpperCase() : 'SUP-101';
}

function inferRole(designation: string, employeeCode: string): 'SUPERVISOR' | 'EMPLOYEE' {
  if (
    designation.toLowerCase().includes('supervisor') ||
    employeeCode.toUpperCase().startsWith('SUP')
  ) {
    return 'SUPERVISOR';
  }
  return 'EMPLOYEE';
}

function parseCsvRows(csvContent: string): MasterStaffRowInput[] {
  const lines = (csvContent || '')
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter(Boolean);
  if (lines.length <= 1) return [];

  const splitLine = (line: string): string[] => {
    const out: string[] = [];
    let current = '';
    let inQuotes = false;
    for (let i = 0; i < line.length; i++) {
      const ch = line[i];
      if (ch === '"') {
        if (inQuotes && line[i + 1] === '"') {
          current += '"';
          i++;
        } else {
          inQuotes = !inQuotes;
        }
      } else if (ch === ',' && !inQuotes) {
        out.push(current.trim());
        current = '';
      } else {
        current += ch;
      }
    }
    out.push(current.trim());
    return out;
  };

  return lines.slice(1).map((line) => {
    const cols = splitLine(line);
    const get = (idx: number) => (cols[idx] || '').replace(/^'/, '').trim();
    return {
      employeeCode: get(0),
      employeeName: get(1),
      mobileNumber: get(2),
      designation: get(3) || 'Housekeeping Staff',
      department: get(4) || 'Facility Operations',
      companySite: get(5) || 'KV Workplace Enterprise Pvt. Ltd.',
      building: get(6) || 'Tower A (HQ)',
      floor: get(7) || '7th Floor',
      assignedSupervisor: get(8) || 'Rajesh Verma (SUP-101)',
      employmentStatus: get(9) || 'Active',
    };
  });
}

@Controller('api/v1')
export class MasterStaffRosterFeedbackController {
  private async resolveCompanyContext(userId: string): Promise<{ companyCode: string; companySite: string; actorCode: string }> {
    const res = await pool.query(
      `SELECT employee_code, COALESCE(company_code, 'KV_DEFAULT') AS company_code,
              COALESCE(company_site, 'KV Workplace Enterprise Pvt. Ltd.') AS company_site
       FROM employees WHERE id = $1 LIMIT 1`,
      [userId],
    );
    if (res.rows.length === 0) {
      return {
        companyCode: 'KV_DEFAULT',
        companySite: 'KV Workplace Enterprise Pvt. Ltd.',
        actorCode: 'ADMIN',
      };
    }
    return {
      companyCode: res.rows[0].company_code,
      companySite: res.rows[0].company_site,
      actorCode: res.rows[0].employee_code,
    };
  }

  private async evaluateImportPreview(
    companyCode: string,
    companySite: string,
    rows: MasterStaffRowInput[],
    fileName: string,
  ) {
    const existingRes = await pool.query(
      `SELECT id, employee_code, full_name, is_active, role, company_code
       FROM employees WHERE company_code = $1`,
      [companyCode],
    );
    const existingByCode = new Map<string, any>();
    for (const row of existingRes.rows) {
      existingByCode.set(String(row.employee_code).trim().toUpperCase(), row);
    }

    const seenIds = new Set<string>();
    const seenPhones = new Map<string, string>();
    const validItems: Array<{
      rowNumber: number;
      action: 'CREATE' | 'UPDATE' | 'DEACTIVATE';
      role: 'EMPLOYEE' | 'SUPERVISOR';
      isActive: boolean;
      row: MasterStaffRowInput;
    }> = [];
    const errors: string[] = [];

    rows.forEach((raw, idx) => {
      const rowNum = idx + 2;
      const code = (raw.employeeCode || '').trim().toUpperCase();
      const name = (raw.employeeName || '').trim();
      const phoneDigits = normalizeDigits(raw.mobileNumber || '');
      const statusNorm = (raw.employmentStatus || 'Active').trim().toUpperCase();

      if (!code) {
        errors.push(`Row ${rowNum}: Missing Employee ID.`);
        return;
      }
      if (!name) {
        errors.push(`Row ${rowNum} (${code}): Missing Employee Name.`);
        return;
      }
      if (phoneDigits.length < 10 || phoneDigits.length > 15) {
        errors.push(`Row ${rowNum} (${code}): Invalid Mobile Number '${raw.mobileNumber}' (must be 10–15 digits).`);
        return;
      }
      if (!raw.floor || !raw.floor.trim()) {
        errors.push(`Row ${rowNum} (${code}): Missing Floor assignment.`);
        return;
      }
      if (seenIds.has(code)) {
        errors.push(`Row ${rowNum} (${code}): Duplicate Employee ID inside uploaded file.`);
        return;
      }
      if (seenPhones.has(phoneDigits)) {
        errors.push(`Row ${rowNum} (${code}): Duplicate Mobile Number also used by ${seenPhones.get(phoneDigits)}.`);
        return;
      }
      const isActive = statusNorm !== 'INACTIVE' && statusNorm !== 'TERMINATED' && statusNorm !== 'DISABLED';
      if (
        !['ACTIVE', 'INACTIVE', 'TERMINATED', 'DISABLED', 'ON_LEAVE', ''].includes(statusNorm)
      ) {
        errors.push(`Row ${rowNum} (${code}): Invalid Employment Status '${raw.employmentStatus}'. Use Active or Inactive.`);
        return;
      }

      seenIds.add(code);
      seenPhones.set(phoneDigits, code);

      const existing = existingByCode.get(code);
      const action: 'CREATE' | 'UPDATE' | 'DEACTIVATE' =
        !existing ? 'CREATE' : !isActive ? 'DEACTIVATE' : 'UPDATE';

      validItems.push({
        rowNumber: rowNum,
        action,
        role: inferRole(raw.designation || '', code),
        isActive,
        row: {
          employeeCode: code,
          employeeName: name,
          mobileNumber: raw.mobileNumber.trim(),
          designation: (raw.designation || 'Housekeeping Staff').trim(),
          department: (raw.department || 'Facility Operations').trim(),
          companySite: (raw.companySite || companySite).trim(),
          building: (raw.building || 'Tower A (HQ)').trim(),
          floor: raw.floor.trim(),
          assignedSupervisor: (raw.assignedSupervisor || 'Rajesh Verma (SUP-101)').trim(),
          employmentStatus: isActive ? 'Active' : 'Inactive',
        },
      });
    });

    const preservedMissingStaffCount = existingRes.rows.filter(
      (r) => r.role !== 'ADMIN' && !seenIds.has(String(r.employee_code).trim().toUpperCase()),
    ).length;

    return {
      fileName: fileName || 'master_staff_import.csv',
      totalRows: rows.length,
      createCount: validItems.filter((i) => i.action === 'CREATE').length,
      updateCount: validItems.filter((i) => i.action === 'UPDATE').length,
      deactivateCount: validItems.filter((i) => i.action === 'DEACTIVATE').length,
      preservedMissingStaffCount,
      validItems,
      errors,
    };
  }

  // ============================================================================================
  // 1. MASTER STAFF SHEET — EXCEL TEMPLATE, EXPORT, PREVIEW, CONFIRM & HISTORY (ADMIN ONLY)
  // ============================================================================================

  @Get('admin/master-staff/template')
  async downloadTemplate(@Headers('authorization') auth?: string) {
    const user = verifyBearerToken(auth);
    requireRoles(user, ['ADMIN']);
    const ctx = await this.resolveCompanyContext(user.sub);

    const sampleRows = [
      ['SUP-101', 'Rajesh Verma', '+91 9876540101', 'Floor Supervisor', 'Facility Operations', ctx.companySite, 'Tower A (HQ)', '7th Floor', 'Rajesh Verma (SUP-101)', 'Active'],
      ['EMP001', 'Priya Sharma', '+91 9876540001', 'Senior Housekeeping Staff', 'Housekeeping', ctx.companySite, 'Tower A (HQ)', '7th Floor', 'Rajesh Verma (SUP-101)', 'Active'],
    ];
    const csv = [
      MASTER_HEADERS.map(neutralizeSpreadsheetCell).join(','),
      ...sampleRows.map((r) => r.map(neutralizeSpreadsheetCell).join(',')),
    ].join('\n');

    return {
      fileName: 'KVWorkplace_Master_Staff_Template.csv',
      headers: MASTER_HEADERS,
      csvContent: csv,
    };
  }

  @Get('admin/master-staff/export')
  async exportExistingStaff(@Headers('authorization') auth?: string) {
    const user = verifyBearerToken(auth);
    requireRoles(user, ['ADMIN']);
    const ctx = await this.resolveCompanyContext(user.sub);

    const res = await pool.query(
      `SELECT employee_code, full_name, contact_number, designation, department,
              company_site, building_name, assigned_floor_name,
              assigned_supervisor_name, assigned_supervisor_code, is_active
       FROM employees
       WHERE company_code = $1 AND role <> 'ADMIN'
       ORDER BY role DESC, employee_code ASC`,
      [ctx.companyCode],
    );

    const rows = res.rows.map((e) => [
      e.employee_code,
      e.full_name,
      e.contact_number || '',
      e.designation || 'Housekeeping Staff',
      e.department || 'Facility Operations',
      e.company_site || ctx.companySite,
      e.building_name || 'Tower A (HQ)',
      e.assigned_floor_name || '7th Floor',
      e.assigned_supervisor_name
        ? `${e.assigned_supervisor_name} (${e.assigned_supervisor_code || 'SUP-101'})`
        : e.assigned_supervisor_code || 'SUP-101',
      e.is_active ? 'Active' : 'Inactive',
    ]);

    const csv = [
      MASTER_HEADERS.map(neutralizeSpreadsheetCell).join(','),
      ...rows.map((r) => r.map(neutralizeSpreadsheetCell).join(',')),
    ].join('\n');

    return {
      fileName: 'KVWorkplace_Master_Staff_Export.csv',
      headers: MASTER_HEADERS,
      totalCount: rows.length,
      csvContent: csv,
    };
  }

  @Post('admin/master-staff/import/preview')
  async previewImport(
    @Headers('authorization') auth: string | undefined,
    @Body() body: { fileName?: string; csvContent?: string; rows?: MasterStaffRowInput[] },
  ) {
    const user = verifyBearerToken(auth);
    requireRoles(user, ['ADMIN']);
    const ctx = await this.resolveCompanyContext(user.sub);

    const parsedRows = Array.isArray(body?.rows)
      ? body.rows
      : parseCsvRows(body?.csvContent || '');
    return this.evaluateImportPreview(ctx.companyCode, ctx.companySite, parsedRows, body?.fileName || 'master_staff.csv');
  }

  @Post('admin/master-staff/import/confirm')
  async confirmImport(
    @Headers('authorization') auth: string | undefined,
    @Body() body: { fileName?: string; csvContent?: string; rows?: MasterStaffRowInput[] },
  ) {
    const user = verifyBearerToken(auth);
    requireRoles(user, ['ADMIN']);
    const ctx = await this.resolveCompanyContext(user.sub);

    const parsedRows = Array.isArray(body?.rows)
      ? body.rows
      : parseCsvRows(body?.csvContent || '');
    const preview = await this.evaluateImportPreview(
      ctx.companyCode,
      ctx.companySite,
      parsedRows,
      body?.fileName || 'master_staff.csv',
    );

    if (preview.validItems.length === 0 && preview.errors.length === 0) {
      throw new HttpException('No staff rows found to import.', HttpStatus.BAD_REQUEST);
    }

    const client = await pool.connect();
    try {
      await client.query('BEGIN');

      // Process supervisors first so updated phone numbers cascade to staff
      const ordered = [...preview.validItems].sort((a, b) =>
        a.role === 'SUPERVISOR' && b.role !== 'SUPERVISOR' ? -1 : 1,
      );

      let created = 0;
      let updated = 0;
      let deactivated = 0;

      for (const item of ordered) {
        const r = item.row;
        const supCode = extractSupervisorCode(r.assignedSupervisor);
        const supLookup = await client.query(
          `SELECT employee_code, full_name, contact_number FROM employees
           WHERE company_code = $1 AND UPPER(employee_code) = UPPER($2) LIMIT 1`,
          [ctx.companyCode, supCode],
        );
        const supName = supLookup.rows[0]?.full_name || r.assignedSupervisor.replace(/\s*\([^)]*\)/, '').trim();
        const supPhone = supLookup.rows[0]?.contact_number || '+91 9876540101';

        const existingRes = await client.query(
          `SELECT id FROM employees WHERE company_code = $1 AND UPPER(employee_code) = UPPER($2) LIMIT 1`,
          [ctx.companyCode, r.employeeCode],
        );

        if (existingRes.rows.length === 0) {
          created++;
          await client.query(
            `INSERT INTO employees (
               employee_code, full_name, contact_number, role, designation, department,
               company_code, company_site, building_name, assigned_floor_name,
               assigned_supervisor_code, assigned_supervisor_name, assigned_supervisor_phone,
               is_active
             ) VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14)`,
            [
              r.employeeCode,
              r.employeeName,
              r.mobileNumber,
              item.role,
              r.designation,
              r.department,
              ctx.companyCode,
              ctx.companySite,
              r.building,
              r.floor,
              supCode,
              supName,
              supPhone,
              item.isActive,
            ],
          );
        } else {
          if (item.action === 'DEACTIVATE') deactivated++;
          else updated++;
          await client.query(
            `UPDATE employees
             SET full_name = $1,
                 contact_number = $2,
                 designation = $3,
                 department = $4,
                 company_site = $5,
                 building_name = $6,
                 assigned_floor_name = $7,
                 assigned_supervisor_code = $8,
                 assigned_supervisor_name = $9,
                 assigned_supervisor_phone = $10,
                 is_active = $11
             WHERE id = $12`,
            [
              r.employeeName,
              r.mobileNumber,
              r.designation,
              r.department,
              ctx.companySite,
              r.building,
              r.floor,
              supCode,
              supName,
              supPhone,
              item.isActive,
              existingRes.rows[0].id,
            ],
          );
        }

        // Propagate updated supervisor contact details automatically to all assigned staff
        if (item.role === 'SUPERVISOR') {
          await client.query(
            `UPDATE employees
             SET assigned_supervisor_name = $1,
                 assigned_supervisor_phone = $2
             WHERE company_code = $3 AND UPPER(assigned_supervisor_code) = UPPER($4)`,
            [r.employeeName, r.mobileNumber, ctx.companyCode, r.employeeCode],
          );
        }
      }

      const histRes = await client.query(
        `INSERT INTO staff_import_history (
           company_code, file_name, imported_by_id, imported_by_code,
           total_rows, created_count, updated_count, deactivated_count,
           skipped_count, error_count, error_report_json
         ) VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11::jsonb)
         RETURNING *`,
        [
          ctx.companyCode,
          preview.fileName,
          user.sub,
          ctx.actorCode,
          preview.totalRows,
          created,
          updated,
          deactivated,
          preview.errors.length,
          preview.errors.length,
          JSON.stringify(preview.errors),
        ],
      );

      await client.query('COMMIT');
      return {
        history: histRes.rows[0],
        preservedMissingStaffCount: preview.preservedMissingStaffCount,
      };
    } catch (err) {
      await client.query('ROLLBACK');
      throw err;
    } finally {
      client.release();
    }
  }

  @Get('admin/master-staff/import-history')
  async listImportHistory(@Headers('authorization') auth?: string) {
    const user = verifyBearerToken(auth);
    requireRoles(user, ['ADMIN']);
    const ctx = await this.resolveCompanyContext(user.sub);
    const res = await pool.query(
      `SELECT * FROM staff_import_history
       WHERE company_code = $1
       ORDER BY imported_at DESC
       LIMIT 50`,
      [ctx.companyCode],
    );
    return { history: res.rows };
  }

  // ============================================================================================
  // 2. SUPERVISOR DAILY SHIFT ROSTER & ADMIN MONITOR
  // ============================================================================================

  @Get('roster')
  async listDailyRoster(
    @Headers('authorization') auth?: string,
    @Query('date') rosterDate?: string,
    @Query('building') building?: string,
    @Query('floor') floor?: string,
  ) {
    const user = verifyBearerToken(auth);
    const ctx = await this.resolveCompanyContext(user.sub);
    const params: any[] = [ctx.companyCode];
    const where: string[] = ['r.company_code = $1'];

    if (user.role === 'EMPLOYEE') {
      params.push(user.sub);
      where.push(`r.employee_id = $${params.length}`);
    }
    if (rosterDate && /^\d{4}-\d{2}-\d{2}$/.test(rosterDate)) {
      params.push(rosterDate);
      where.push(`r.roster_date = $${params.length}`);
    }
    if (building && building !== 'ALL') {
      params.push(building);
      where.push(`LOWER(r.building_name) = LOWER($${params.length})`);
    }
    if (floor && floor !== 'ALL') {
      params.push(floor);
      where.push(`LOWER(r.floor_name) = LOWER($${params.length})`);
    }

    const res = await pool.query(
      `SELECT r.*, e.contact_number, e.designation, e.is_active
       FROM daily_shift_rosters r
       JOIN employees e ON e.id = r.employee_id
       WHERE ${where.join(' AND ')}
       ORDER BY r.roster_date DESC, r.building_name ASC, r.floor_name ASC, r.employee_code ASC
       LIMIT 200`,
      params,
    );
    return { rosters: res.rows };
  }

  @Post('roster')
  async upsertRoster(
    @Headers('authorization') auth: string | undefined,
    @Body()
    body: {
      rosterDate?: string;
      employeeId: string;
      buildingName: string;
      floorName: string;
      workArea: string;
      shiftName: string;
      startTime: string;
      endTime: string;
      notes?: string;
    },
  ) {
    const user = verifyBearerToken(auth);
    requireRoles(user, ['ADMIN', 'SUPERVISOR']);
    const ctx = await this.resolveCompanyContext(user.sub);

    if (!body?.employeeId || !body?.floorName) {
      throw new HttpException('employeeId and floorName are required.', HttpStatus.BAD_REQUEST);
    }

    const actorRes = await pool.query(
      `SELECT employee_code, full_name, contact_number, authorized_locations FROM employees WHERE id = $1 LIMIT 1`,
      [user.sub],
    );
    const actor = actorRes.rows[0];

    const empRes = await pool.query(
      `SELECT id, employee_code, full_name, is_active, company_code
       FROM employees WHERE id = $1 AND company_code = $2 LIMIT 1`,
      [body.employeeId, ctx.companyCode],
    );
    if (empRes.rows.length === 0) {
      throw new HttpException('Employee not found in your company.', HttpStatus.NOT_FOUND);
    }
    const emp = empRes.rows[0];
    if (!emp.is_active) {
      throw new HttpException(
        `Inactive employee ${emp.employee_code} cannot be assigned to a shift roster.`,
        HttpStatus.BAD_REQUEST,
      );
    }

    const building = (body.buildingName || 'Tower A (HQ)').trim();
    const floor = body.floorName.trim();
    const workArea = (body.workArea || 'General').trim();
    const shiftName = (body.shiftName || 'Morning Shift').trim();
    const startTime = (body.startTime || '07:00').trim();
    const endTime = (body.endTime || '16:00').trim();
    const rosterDate =
      body.rosterDate && /^\d{4}-\d{2}-\d{2}$/.test(body.rosterDate)
        ? body.rosterDate
        : new Date().toISOString().slice(0, 10);

    if (user.role === 'SUPERVISOR' && actor?.authorized_locations) {
      const allowed = String(actor.authorized_locations)
        .split(',')
        .map((s: string) => s.trim().toLowerCase())
        .filter(Boolean);
      if (
        allowed.length > 0 &&
        !allowed.some((tok: string) => building.toLowerCase().includes(tok) || floor.toLowerCase().includes(tok))
      ) {
        throw new HttpException(
          `Supervisor ${ctx.actorCode} is not authorized to schedule shifts for ${building} • ${floor}.`,
          HttpStatus.FORBIDDEN,
        );
      }
    }

    const rosterRes = await pool.query(
      `INSERT INTO daily_shift_rosters (
         company_code, roster_date, employee_id, employee_code, employee_name,
         building_name, floor_name, work_area, shift_name, start_time, end_time,
         notes, updated_by_code, updated_by_role, updated_at
       ) VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,NOW())
       ON CONFLICT (company_code, roster_date, employee_id)
       DO UPDATE SET
         building_name = EXCLUDED.building_name,
         floor_name = EXCLUDED.floor_name,
         work_area = EXCLUDED.work_area,
         shift_name = EXCLUDED.shift_name,
         start_time = EXCLUDED.start_time,
         end_time = EXCLUDED.end_time,
         notes = EXCLUDED.notes,
         updated_by_code = EXCLUDED.updated_by_code,
         updated_by_role = EXCLUDED.updated_by_role,
         updated_at = NOW()
       RETURNING *`,
      [
        ctx.companyCode,
        rosterDate,
        emp.id,
        emp.employee_code,
        emp.full_name,
        building,
        floor,
        workArea,
        shiftName,
        startTime,
        endTime,
        (body.notes || '').trim(),
        ctx.actorCode,
        user.role,
      ],
    );

    // Automatically synchronize employee record so Floor Directory & Staff App reflect changes immediately
    await pool.query(
      `UPDATE employees
       SET building_name = $1,
           assigned_floor_name = $2,
           assigned_area_name = $3,
           shift_name = $4,
           shift_start_time = $5,
           shift_end_time = $6,
           assigned_supervisor_code = CASE WHEN $7 = 'SUPERVISOR' THEN $8 ELSE assigned_supervisor_code END,
           assigned_supervisor_name = CASE WHEN $7 = 'SUPERVISOR' THEN $9 ELSE assigned_supervisor_name END,
           assigned_supervisor_phone = CASE WHEN $7 = 'SUPERVISOR' THEN $10 ELSE assigned_supervisor_phone END
       WHERE id = $11`,
      [
        building,
        floor,
        workArea,
        shiftName,
        startTime,
        endTime,
        user.role,
        ctx.actorCode,
        actor?.full_name || ctx.actorCode,
        actor?.contact_number || '+91 9876540101',
        emp.id,
      ],
    );

    return { roster: rosterRes.rows[0] };
  }

  @Put('roster/:id')
  async updateRosterById(
    @Headers('authorization') auth: string | undefined,
    @Param('id') id: string,
    @Body()
    body: {
      buildingName?: string;
      floorName?: string;
      workArea?: string;
      shiftName?: string;
      startTime?: string;
      endTime?: string;
      notes?: string;
    },
  ) {
    const user = verifyBearerToken(auth);
    requireRoles(user, ['ADMIN', 'SUPERVISOR']);
    const ctx = await this.resolveCompanyContext(user.sub);

    const existing = await pool.query(
      `SELECT * FROM daily_shift_rosters WHERE id = $1 AND company_code = $2 LIMIT 1`,
      [id, ctx.companyCode],
    );
    if (existing.rows.length === 0) {
      throw new HttpException('Roster entry not found.', HttpStatus.NOT_FOUND);
    }
    const row = existing.rows[0];
    return this.upsertRoster(auth, {
      rosterDate: String(row.roster_date).slice(0, 10),
      employeeId: row.employee_id,
      buildingName: body.buildingName || row.building_name,
      floorName: body.floorName || row.floor_name,
      workArea: body.workArea || row.work_area,
      shiftName: body.shiftName || row.shift_name,
      startTime: body.startTime || row.start_time,
      endTime: body.endTime || row.end_time,
      notes: body.notes ?? row.notes,
    });
  }

  // ============================================================================================
  // 3. SUPERVISOR FLOOR-WISE STAFF DIRECTORY & STAFF ASSIGNED SUPERVISOR CONTACT
  // ============================================================================================

  @Get('supervisor/floor-directory')
  async getFloorDirectory(
    @Headers('authorization') auth?: string,
    @Query('building') building?: string,
    @Query('floor') floor?: string,
  ) {
    const user = verifyBearerToken(auth);
    requireRoles(user, ['ADMIN', 'SUPERVISOR']);
    const ctx = await this.resolveCompanyContext(user.sub);

    const params: any[] = [ctx.companyCode];
    const where = [`company_code = $1`, `role = 'EMPLOYEE'`, `is_active = TRUE`];

    if (building && building !== 'ALL') {
      params.push(building);
      where.push(`LOWER(building_name) = LOWER($${params.length})`);
    }
    if (floor && floor !== 'ALL') {
      params.push(floor);
      where.push(`LOWER(assigned_floor_name) = LOWER($${params.length})`);
    }

    const res = await pool.query(
      `SELECT id, employee_code, full_name, contact_number, designation, department,
              building_name, assigned_floor_name, assigned_area_name,
              shift_name, shift_start_time, shift_end_time
       FROM employees
       WHERE ${where.join(' AND ')}
       ORDER BY building_name ASC, assigned_floor_name ASC, assigned_area_name ASC, employee_code ASC`,
      params,
    );
    return { staff: res.rows };
  }

  @Get('staff/assigned-supervisor')
  async getAssignedSupervisor(@Headers('authorization') auth?: string) {
    const user = verifyBearerToken(auth);
    const ctx = await this.resolveCompanyContext(user.sub);

    const staffRes = await pool.query(
      `SELECT assigned_supervisor_code, assigned_supervisor_name, assigned_supervisor_phone
       FROM employees WHERE id = $1 AND company_code = $2 LIMIT 1`,
      [user.sub, ctx.companyCode],
    );
    const staff = staffRes.rows[0];
    if (!staff) {
      throw new HttpException('Staff profile not found.', HttpStatus.NOT_FOUND);
    }

    const supRes = await pool.query(
      `SELECT employee_code, full_name, designation, contact_number, shift_name, shift_start_time, shift_end_time
       FROM employees
       WHERE company_code = $1 AND role = 'SUPERVISOR' AND is_active = TRUE
         AND UPPER(employee_code) = UPPER($2)
       LIMIT 1`,
      [ctx.companyCode, staff.assigned_supervisor_code || 'SUP-101'],
    );
    const sup = supRes.rows[0];
    return {
      supervisor: {
        employeeCode: sup?.employee_code || staff.assigned_supervisor_code || 'SUP-101',
        fullName: sup?.full_name || staff.assigned_supervisor_name || 'Assigned Supervisor',
        designation: sup?.designation || 'Floor Supervisor',
        mobileNumber: sup?.contact_number || staff.assigned_supervisor_phone || '+91 9876540101',
        shiftWindow: sup
          ? `${sup.shift_name} (${sup.shift_start_time}–${sup.shift_end_time})`
          : 'On Duty',
      },
    };
  }

  private normalizeShiftBucket(rawShift?: string | null): string {
    const text = (rawShift || '').trim().toLowerCase();
    if (text.includes('night') || text.includes('shift 3') || text.includes('shift c')) {
      return 'Night Shift';
    }
    if (text.includes('afternoon') || text.includes('evening') || text.includes('shift 2') || text.includes('shift b')) {
      return 'Afternoon Shift';
    }
    return 'Morning Shift';
  }

  private normalizeGender(raw?: string | null): 'FEMALE' | 'MALE' {
    const t = (raw || '').trim().toUpperCase();
    if (t === 'FEMALE' || t === 'F' || t === 'LADIES' || t === 'LADY') return 'FEMALE';
    return 'MALE';
  }

  /**
   * CALLING PRIORITY – SHIFT-WISE CONTACTS:
   * 1st Preference: Current Shift Mobile
   * 2nd Preference (Ladies Staff): On-Duty Ladies Supervisor ONLY
   * 2nd Preference (Gents Staff):  On-Duty Gents Supervisor ONLY
   */
  @Get('staff/calling-priority')
  async getStaffCallingPriority(@Headers('authorization') auth?: string) {
    const user = verifyBearerToken(auth);
    const ctx = await this.resolveCompanyContext(user.sub);

    const staffRes = await pool.query(
      `SELECT id, employee_code, full_name, gender, shift_name, assigned_supervisor_code
       FROM employees
       WHERE id = $1 AND company_code = $2
       LIMIT 1`,
      [user.sub, ctx.companyCode],
    );
    const staff = staffRes.rows[0];
    if (!staff) {
      throw new HttpException('Staff profile not found.', HttpStatus.NOT_FOUND);
    }

    const rosterRes = await pool.query(
      `SELECT shift_name, start_time, end_time
       FROM daily_shift_rosters
       WHERE company_code = $1 AND employee_id = $2 AND roster_date = CURRENT_DATE
       LIMIT 1`,
      [ctx.companyCode, staff.id],
    );
    const currentShift = this.normalizeShiftBucket(
      rosterRes.rows[0]?.shift_name || staff.shift_name,
    );
    const staffGender = this.normalizeGender(staff.gender);

    // 1st Preference: Current Shift Mobile
    const shiftMobileRes = await pool.query(
      `SELECT contact_name, role_title, phone_number, shift_name, shift_window
       FROM shift_contact_directory
       WHERE company_code = $1 AND is_active = TRUE AND contact_type = 'SHIFT_MOBILE'
       ORDER BY (LOWER(shift_name) = LOWER($2)) DESC, updated_at DESC
       LIMIT 1`,
      [ctx.companyCode, currentShift],
    );

    // 2nd Preference: Strictly Gender-Matched On-Duty Supervisor for Current Shift
    const supEmpRes = await pool.query(
      `SELECT employee_code, full_name, designation, contact_number, shift_name, shift_start_time, shift_end_time
       FROM employees
       WHERE company_code = $1 AND role = 'SUPERVISOR' AND is_active = TRUE
         AND UPPER(COALESCE(gender, 'MALE')) = $2
       ORDER BY
         (LOWER(COALESCE(shift_name, '')) LIKE LOWER($3)) DESC,
         (UPPER(employee_code) = UPPER($4)) DESC
       LIMIT 1`,
      [ctx.companyCode, staffGender, `%${currentShift.split(' ')[0]}%`, staff.assigned_supervisor_code || ''],
    );

    const supDirRes = await pool.query(
      `SELECT contact_name, role_title, phone_number, shift_name, shift_window
       FROM shift_contact_directory
       WHERE company_code = $1 AND is_active = TRUE
         AND contact_type = 'SUPERVISOR'
         AND UPPER(supervisor_gender) = $2
       ORDER BY (LOWER(shift_name) = LOWER($3)) DESC, updated_at DESC
       LIMIT 1`,
      [ctx.companyCode, staffGender, currentShift],
    );

    const contacts: Array<Record<string, any>> = [];
    if (shiftMobileRes.rows[0]) {
      const m = shiftMobileRes.rows[0];
      contacts.push({
        priority: 1,
        preference: 'FIRST_PREFERENCE_SHIFT_MOBILE',
        preferenceLabel: '1st Preference • Shift Mobile',
        contactType: 'SHIFT_MOBILE',
        fullName: m.contact_name,
        roleTitle: m.role_title,
        phoneNumber: m.phone_number,
        shiftName: currentShift,
        shiftWindow: m.shift_window,
      });
    }

    const supEmp = supEmpRes.rows[0];
    const supDir = supDirRes.rows[0];
    const supEmpMatchesShift =
      supEmp && this.normalizeShiftBucket(supEmp.shift_name) === currentShift;

    if (supEmpMatchesShift) {
      contacts.push({
        priority: 2,
        preference:
          staffGender === 'FEMALE'
            ? 'SECOND_PREFERENCE_LADIES_SUPERVISOR'
            : 'SECOND_PREFERENCE_GENTS_SUPERVISOR',
        preferenceLabel:
          staffGender === 'FEMALE'
            ? '2nd Preference • On-Duty Ladies Supervisor'
            : '2nd Preference • On-Duty Gents Supervisor',
        contactType: 'SUPERVISOR',
        employeeCode: supEmp.employee_code,
        fullName: `${supEmp.full_name} (${supEmp.employee_code})`,
        roleTitle:
          staffGender === 'FEMALE' ? 'On-Duty Ladies Supervisor' : 'On-Duty Gents Supervisor',
        phoneNumber: supEmp.contact_number,
        shiftName: currentShift,
        shiftWindow: `${supEmp.shift_name} (${supEmp.shift_start_time}–${supEmp.shift_end_time})`,
        genderScope: staffGender,
      });
    } else if (supDir) {
      contacts.push({
        priority: 2,
        preference:
          staffGender === 'FEMALE'
            ? 'SECOND_PREFERENCE_LADIES_SUPERVISOR'
            : 'SECOND_PREFERENCE_GENTS_SUPERVISOR',
        preferenceLabel:
          staffGender === 'FEMALE'
            ? '2nd Preference • On-Duty Ladies Supervisor'
            : '2nd Preference • On-Duty Gents Supervisor',
        contactType: 'SUPERVISOR',
        fullName: supDir.contact_name,
        roleTitle: supDir.role_title,
        phoneNumber: supDir.phone_number,
        shiftName: currentShift,
        shiftWindow: supDir.shift_window,
        genderScope: staffGender,
      });
    } else if (supEmp) {
      contacts.push({
        priority: 2,
        preference:
          staffGender === 'FEMALE'
            ? 'SECOND_PREFERENCE_LADIES_SUPERVISOR'
            : 'SECOND_PREFERENCE_GENTS_SUPERVISOR',
        preferenceLabel:
          staffGender === 'FEMALE'
            ? '2nd Preference • On-Duty Ladies Supervisor'
            : '2nd Preference • On-Duty Gents Supervisor',
        contactType: 'SUPERVISOR',
        employeeCode: supEmp.employee_code,
        fullName: `${supEmp.full_name} (${supEmp.employee_code})`,
        roleTitle:
          staffGender === 'FEMALE' ? 'On-Duty Ladies Supervisor' : 'On-Duty Gents Supervisor',
        phoneNumber: supEmp.contact_number,
        shiftName: currentShift,
        shiftWindow: `${supEmp.shift_name} (${supEmp.shift_start_time}–${supEmp.shift_end_time})`,
        genderScope: staffGender,
      });
    }

    return {
      currentShift,
      staffGender,
      staffGroupLabel: staffGender === 'FEMALE' ? 'Ladies Staff' : 'Gents Staff',
      contacts,
    };
  }

  @Get('admin/shift-contacts')
  async listAdminShiftContacts(@Headers('authorization') auth?: string) {
    const user = verifyBearerToken(auth);
    requireRoles(user, ['ADMIN']);
    const ctx = await this.resolveCompanyContext(user.sub);
    const res = await pool.query(
      `SELECT * FROM shift_contact_directory
       WHERE company_code = $1
       ORDER BY shift_name ASC, contact_type ASC, supervisor_gender ASC`,
      [ctx.companyCode],
    );
    return { contacts: res.rows };
  }

  @Post('admin/shift-contacts')
  async upsertAdminShiftContact(
    @Headers('authorization') auth: string | undefined,
    @Body()
    body: {
      id?: string;
      shiftName: string;
      contactType: 'SHIFT_MOBILE' | 'SUPERVISOR';
      supervisorGender?: 'ALL' | 'FEMALE' | 'MALE';
      contactName: string;
      roleTitle?: string;
      phoneNumber: string;
      shiftWindow?: string;
      isActive?: boolean;
    },
  ) {
    const user = verifyBearerToken(auth);
    requireRoles(user, ['ADMIN']);
    const ctx = await this.resolveCompanyContext(user.sub);

    const contactName = (body?.contactName || '').trim();
    const phoneNumber = (body?.phoneNumber || '').trim();
    if (!contactName || phoneNumber.replace(/\D/g, '').length < 7) {
      throw new HttpException(
        'Provide a contact name and valid phone number.',
        HttpStatus.BAD_REQUEST,
      );
    }

    const contactType = body.contactType === 'SHIFT_MOBILE' ? 'SHIFT_MOBILE' : 'SUPERVISOR';
    const shiftName = this.normalizeShiftBucket(body.shiftName);
    const supervisorGender =
      contactType === 'SHIFT_MOBILE' ? 'ALL' : this.normalizeGender(body.supervisorGender);
    const roleTitle =
      (body.roleTitle || '').trim() ||
      (contactType === 'SHIFT_MOBILE'
        ? 'Current Shift Mobile'
        : supervisorGender === 'FEMALE'
          ? 'On-Duty Ladies Supervisor'
          : 'On-Duty Gents Supervisor');
    const shiftWindow = (body.shiftWindow || '').trim() || '07:00 – 16:00';
    const isActive = body.isActive !== false;

    if (body.id) {
      const upd = await pool.query(
        `UPDATE shift_contact_directory
         SET shift_name = $1, contact_type = $2, supervisor_gender = $3,
             contact_name = $4, role_title = $5, phone_number = $6,
             shift_window = $7, is_active = $8, updated_by_code = $9, updated_at = NOW()
         WHERE id = $10 AND company_code = $11
         RETURNING *`,
        [
          shiftName,
          contactType,
          supervisorGender,
          contactName,
          roleTitle,
          phoneNumber,
          shiftWindow,
          isActive,
          ctx.actorCode,
          body.id,
          ctx.companyCode,
        ],
      );
      if (upd.rows.length === 0) {
        throw new HttpException('Shift contact not found.', HttpStatus.NOT_FOUND);
      }
      return { contact: upd.rows[0] };
    }

    const ins = await pool.query(
      `INSERT INTO shift_contact_directory (
         company_code, shift_name, contact_type, supervisor_gender,
         contact_name, role_title, phone_number, shift_window, is_active, updated_by_code
       ) VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10)
       RETURNING *`,
      [
        ctx.companyCode,
        shiftName,
        contactType,
        supervisorGender,
        contactName,
        roleTitle,
        phoneNumber,
        shiftWindow,
        isActive,
        ctx.actorCode,
      ],
    );
    return { contact: ins.rows[0] };
  }

  // ============================================================================================
  // 4. FEEDBACK & CHANGE REQUESTS (STAFF, SUPERVISOR & ADMIN -> BACKEND TEAM)
  // ============================================================================================

  @Get('feedback')
  async listFeedback(@Headers('authorization') auth?: string) {
    const user = verifyBearerToken(auth);
    const ctx = await this.resolveCompanyContext(user.sub);

    let query = `SELECT * FROM feedback_requests WHERE company_code = $1`;
    const params: any[] = [ctx.companyCode];

    if (user.role === 'EMPLOYEE') {
      params.push(user.sub);
      query += ` AND submitted_by_id = $2`;
    } else if (user.role === 'SUPERVISOR') {
      params.push(user.sub);
      query += ` AND (submitted_by_id = $2 OR submitted_by_role = 'EMPLOYEE')`;
    }
    query += ` ORDER BY created_at DESC LIMIT 100`;

    const res = await pool.query(query, params);
    return { feedback: res.rows };
  }

  @Post('feedback')
  async submitFeedback(
    @Headers('authorization') auth: string | undefined,
    @Body()
    body: {
      category?: string;
      priority?: string;
      title: string;
      description: string;
    },
  ) {
    const user = verifyBearerToken(auth);
    const ctx = await this.resolveCompanyContext(user.sub);

    const title = (body?.title || '').trim();
    const description = (body?.description || '').trim();
    if (title.length < 3 || description.length < 8) {
      throw new HttpException(
        'Provide a title (min 3 chars) and clear description (min 8 chars).',
        HttpStatus.BAD_REQUEST,
      );
    }

    const actorRes = await pool.query(
      `SELECT employee_code, full_name FROM employees WHERE id = $1 LIMIT 1`,
      [user.sub],
    );
    const actorName = actorRes.rows[0]?.full_name || ctx.actorCode;
    const priority = FEEDBACK_PRIORITIES.includes((body?.priority || '').toUpperCase())
      ? (body?.priority || 'MEDIUM').toUpperCase()
      : 'MEDIUM';
    const category = (body?.category || 'Feature Request').trim().slice(0, 64);

    const countRes = await pool.query(`SELECT COUNT(*)::int AS cnt FROM feedback_requests`);
    const ticketCode = `FDB-${1001 + (countRes.rows[0]?.cnt || 0)}`;

    const res = await pool.query(
      `INSERT INTO feedback_requests (
         ticket_code, company_code, submitted_by_id, submitted_by_code,
         submitted_by_name, submitted_by_role, category, priority, title, description, status
       ) VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,'OPEN')
       RETURNING *`,
      [
        ticketCode,
        ctx.companyCode,
        user.sub,
        ctx.actorCode,
        actorName,
        user.role,
        category,
        priority,
        title.slice(0, 180),
        description,
      ],
    );
    return { feedback: res.rows[0] };
  }

  @Put('feedback/:id')
  async updateFeedback(
    @Headers('authorization') auth: string | undefined,
    @Param('id') id: string,
    @Body() body: { status?: string; backendTeamResponse?: string },
  ) {
    const user = verifyBearerToken(auth);
    requireRoles(user, ['ADMIN']);
    const ctx = await this.resolveCompanyContext(user.sub);

    const nextStatus = (body?.status || 'IN_REVIEW').toUpperCase();
    if (!FEEDBACK_STATUSES.includes(nextStatus)) {
      throw new HttpException('Invalid feedback status.', HttpStatus.BAD_REQUEST);
    }

    const res = await pool.query(
      `UPDATE feedback_requests
       SET status = $1,
           backend_team_response = $2,
           updated_by_code = $3,
           updated_at = NOW()
       WHERE id = $4 AND company_code = $5
       RETURNING *`,
      [nextStatus, (body?.backendTeamResponse || '').trim(), ctx.actorCode, id, ctx.companyCode],
    );
    if (res.rows.length === 0) {
      throw new HttpException('Feedback ticket not found.', HttpStatus.NOT_FOUND);
    }
    return { feedback: res.rows[0] };
  }
}
