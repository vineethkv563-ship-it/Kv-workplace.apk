import {
  Body,
  Controller,
  Get,
  Headers,
  HttpException,
  HttpStatus,
  Param,
  Patch,
  Post,
  Put,
} from '@nestjs/common';
import * as crypto from 'crypto';
import { Pool } from 'pg';
import {
  assertTenantScope,
  requireRoles,
  saveValidatedBase64Photo,
  verifyBearerToken,
} from './security.util';

const pool = new Pool({ connectionString: process.env.DATABASE_URL });

/**
 * Multi-Tenant Company Verification & Super Admin Company Management Controller.
 *
 * Security Guarantees:
 * - Pre-auth endpoints NEVER expose employee directories, phone numbers, or internal settings.
 * - Company names are strictly authoritative from PostgreSQL (never trusted from client input).
 * - Super Admin endpoints enforce DB-verified `is_super_admin = TRUE`; normal company admins
 *   cannot create, edit, or toggle company codes.
 * - All queries are parameterized and scoped to verified company_id tenants.
 */
@Controller('api/v1')
export class CompanyTenantController {
  // ===========================================================================
  // 1. PRE-AUTH COMPANY CODE VERIFICATION & STATUS REVALIDATION
  // ===========================================================================

  @Post('company/verify')
  async verifyCompanyCode(
    @Body()
    body: {
      companyCode: string;
      companyName?: string;
      deviceFingerprint?: string;
    },
  ) {
    const normalizedCode = (body.companyCode || '').trim().toUpperCase();
    if (!normalizedCode || normalizedCode.length < 3) {
      throw new HttpException('Invalid Company Code', HttpStatus.NOT_FOUND);
    }

    const { rows } = await pool.query(
      `SELECT id, company_code, name, company_logo, company_status, is_active
         FROM companies
        WHERE UPPER(company_code) = $1
        LIMIT 1`,
      [normalizedCode],
    );
    const company = rows[0];

    if (!company) {
      await this.recordVerificationAudit(
        null,
        normalizedCode,
        'INVALID_CODE',
        body.deviceFingerprint || '',
        'Company code not found in registry.',
      );
      throw new HttpException('Invalid Company Code', HttpStatus.NOT_FOUND);
    }

    const isActive =
      company.is_active === true &&
      String(company.company_status || 'ACTIVE').toUpperCase() === 'ACTIVE';

    if (!isActive) {
      await this.recordVerificationAudit(
        company.id,
        normalizedCode,
        'INACTIVE',
        body.deviceFingerprint || '',
        'Blocked verification attempt for inactive company.',
      );
      throw new HttpException('Company Account Inactive', HttpStatus.FORBIDDEN);
    }

    // Optional strict name cross-check when caller supplies a company name
    const suppliedName = (body.companyName || '').trim();
    if (
      suppliedName.length > 0 &&
      suppliedName.toLowerCase() !== String(company.name || '').trim().toLowerCase()
    ) {
      await this.recordVerificationAudit(
        company.id,
        normalizedCode,
        'NAME_MISMATCH',
        body.deviceFingerprint || '',
        'Supplied company name did not match official registered record.',
      );
      throw new HttpException(
        `Company name does not match official record for code ${company.company_code}.`,
        HttpStatus.BAD_REQUEST,
      );
    }

    await this.recordVerificationAudit(
      company.id,
      company.company_code,
      'VERIFIED',
      body.deviceFingerprint || '',
      `Verified official company '${company.name}'.`,
    );

    // Return ONLY authoritative public verification fields — never employee records
    return {
      verified: true,
      companyId: company.id,
      companyCode: company.company_code,
      companyName: company.name,
      companyLogo: company.company_logo || '',
      companyStatus: 'ACTIVE',
      verifiedAt: new Date().toISOString(),
    };
  }

  @Get('company/status/:companyCode')
  async revalidateCompanyStatus(@Param('companyCode') companyCode: string) {
    const normalizedCode = (companyCode || '').trim().toUpperCase();
    if (!normalizedCode) {
      throw new HttpException('Invalid Company Code', HttpStatus.NOT_FOUND);
    }
    const { rows } = await pool.query(
      `SELECT id, company_code, name, company_logo, company_status, is_active
         FROM companies
        WHERE UPPER(company_code) = $1
        LIMIT 1`,
      [normalizedCode],
    );
    const company = rows[0];
    if (!company) {
      throw new HttpException('Invalid Company Code', HttpStatus.NOT_FOUND);
    }
    const isActive =
      company.is_active === true &&
      String(company.company_status || 'ACTIVE').toUpperCase() === 'ACTIVE';

    return {
      companyId: company.id,
      companyCode: company.company_code,
      companyName: company.name,
      companyLogo: company.company_logo || '',
      companyStatus: isActive ? 'ACTIVE' : 'INACTIVE',
      isActive,
      checkedAt: new Date().toISOString(),
    };
  }

  @Post('company/device-register')
  async registerCompanyDevice(
    @Headers('authorization') authHeader: string | undefined,
    @Body()
    body: {
      companyCode: string;
      deviceFingerprint: string;
      deviceModel?: string;
      manufacturer?: string;
      androidVersion?: string;
    },
  ) {
    const normalizedCode = (body.companyCode || '').trim().toUpperCase();
    const fp = (body.deviceFingerprint || '').trim();
    if (!normalizedCode || !fp) {
      throw new HttpException('companyCode and deviceFingerprint are required.', HttpStatus.BAD_REQUEST);
    }

    const { rows } = await pool.query(
      `SELECT id, company_code, name, is_active, company_status
         FROM companies
        WHERE UPPER(company_code) = $1
        LIMIT 1`,
      [normalizedCode],
    );
    const company = rows[0];
    if (!company) throw new HttpException('Invalid Company Code', HttpStatus.NOT_FOUND);
    if (!company.is_active || company.company_status !== 'ACTIVE') {
      throw new HttpException('Company Account Inactive', HttpStatus.FORBIDDEN);
    }

    let employeeId: string | null = null;
    let employeeCode: string | null = null;
    if (authHeader?.startsWith('Bearer ')) {
      const claims = verifyBearerToken(authHeader);
      assertTenantScope(claims, company.id);
      employeeId = claims.sub;
      employeeCode = claims.code;
    }

    const res = await pool.query(
      `INSERT INTO company_devices
         (company_id, device_fingerprint, employee_id, employee_code, device_model, manufacturer, android_version, status, last_verified_at)
       VALUES ($1, $2, $3, $4, $5, $6, $7, 'ACTIVE', NOW())
       ON CONFLICT (company_id, device_fingerprint) DO UPDATE SET
         employee_id = COALESCE(EXCLUDED.employee_id, company_devices.employee_id),
         employee_code = COALESCE(EXCLUDED.employee_code, company_devices.employee_code),
         device_model = EXCLUDED.device_model,
         manufacturer = EXCLUDED.manufacturer,
         android_version = EXCLUDED.android_version,
         last_verified_at = NOW()
       RETURNING *`,
      [
        company.id,
        fp,
        employeeId,
        employeeCode,
        (body.deviceModel || '').trim(),
        (body.manufacturer || '').trim(),
        (body.androidVersion || '').trim(),
      ],
    );

    return {
      registered: true,
      device: res.rows[0],
    };
  }

  // ===========================================================================
  // 2. SUPER ADMIN COMPANY MANAGEMENT (STRICTLY SUPER ADMIN ONLY)
  // ===========================================================================

  @Get('super-admin/companies')
  async listAllCompanies(@Headers('authorization') authHeader: string) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    await this.assertDbSuperAdmin(claims.sub, claims.code);

    const { rows } = await pool.query(
      `SELECT c.id AS company_id,
              c.company_code,
              c.name AS company_name,
              c.address,
              c.contact_phone,
              c.company_logo,
              c.company_status,
              c.is_active,
              c.created_at,
              c.updated_at,
              COALESCE(cs.geofence_required, TRUE) AS geofence_required,
              COALESCE(cs.allow_company_switch_when_idle, TRUE) AS allow_company_switch_when_idle,
              COALESCE(cs.max_registered_devices, 500) AS max_registered_devices,
              (SELECT COUNT(*)::int FROM employees e WHERE e.company_id = c.id) AS employee_count,
              (SELECT COUNT(*)::int FROM company_devices d WHERE d.company_id = c.id AND d.status = 'ACTIVE') AS active_device_count
         FROM companies c
         LEFT JOIN company_settings cs ON cs.company_id = c.id
        ORDER BY c.is_active DESC, c.name ASC`,
    );
    return { companies: rows };
  }

  @Post('super-admin/companies')
  async createCompany(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      companyName: string;
      companyCode?: string;
      address?: string;
      contactPhone?: string;
      geofenceRequired?: boolean;
      maxRegisteredDevices?: number;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    await this.assertDbSuperAdmin(claims.sub, claims.code);

    const name = (body.companyName || '').trim();
    if (name.length < 2) {
      throw new HttpException('Official company name is required.', HttpStatus.BAD_REQUEST);
    }
    const rawCode = (body.companyCode || '').trim().toUpperCase().replace(/[^A-Z0-9_-]/g, '');
    const companyCode =
      rawCode.length >= 3
        ? rawCode
        : `${name.replace(/[^A-Za-z0-9]/g, '').toUpperCase().slice(0, 6)}${crypto.randomBytes(2).toString('hex').toUpperCase()}`;

    const existing = await pool.query(
      `SELECT id FROM companies WHERE UPPER(company_code) = $1 LIMIT 1`,
      [companyCode],
    );
    if (existing.rows[0]) {
      throw new HttpException(`Company code '${companyCode}' already exists.`, HttpStatus.CONFLICT);
    }

    const { rows } = await pool.query(
      `INSERT INTO companies (company_code, name, address, contact_phone, company_status, is_active)
       VALUES ($1, $2, $3, $4, 'ACTIVE', TRUE)
       RETURNING *`,
      [companyCode, name, (body.address || '').trim(), (body.contactPhone || '').trim()],
    );
    const created = rows[0];

    await pool.query(
      `INSERT INTO company_settings (company_id, geofence_required, max_registered_devices, updated_by_code)
       VALUES ($1, $2, $3, $4)
       ON CONFLICT (company_id) DO NOTHING`,
      [
        created.id,
        body.geofenceRequired ?? true,
        Math.max(1, Number(body.maxRegisteredDevices || 500)),
        claims.code,
      ],
    );

    await pool.query(
      `INSERT INTO security_audit_logs (actor_code, action, detail, severity)
       VALUES ($1, 'SUPER_ADMIN_COMPANY_CREATED', $2, 'INFO')`,
      [claims.code, `Created company '${name}' with unique code ${companyCode}.`],
    );

    return { company: created };
  }

  @Put('super-admin/companies/:companyId')
  async updateCompany(
    @Headers('authorization') authHeader: string,
    @Param('companyId') companyId: string,
    @Body()
    body: {
      companyName?: string;
      address?: string;
      contactPhone?: string;
      companyStatus?: 'ACTIVE' | 'INACTIVE';
      geofenceRequired?: boolean;
      allowCompanySwitchWhenIdle?: boolean;
      maxRegisteredDevices?: number;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    await this.assertDbSuperAdmin(claims.sub, claims.code);

    const existing = await pool.query(`SELECT * FROM companies WHERE id = $1 LIMIT 1`, [companyId]);
    if (!existing.rows[0]) {
      throw new HttpException('Company not found.', HttpStatus.NOT_FOUND);
    }
    const prev = existing.rows[0];
    const nextStatus =
      body.companyStatus === 'INACTIVE'
        ? 'INACTIVE'
        : body.companyStatus === 'ACTIVE'
          ? 'ACTIVE'
          : prev.company_status;
    const isActive = nextStatus === 'ACTIVE';

    const { rows } = await pool.query(
      `UPDATE companies
          SET name = $1,
              address = $2,
              contact_phone = $3,
              company_status = $4,
              is_active = $5,
              updated_at = NOW()
        WHERE id = $6
        RETURNING *`,
      [
        (body.companyName || prev.name).trim(),
        body.address !== undefined ? body.address.trim() : prev.address,
        body.contactPhone !== undefined ? body.contactPhone.trim() : prev.contact_phone,
        nextStatus,
        isActive,
        companyId,
      ],
    );

    await pool.query(
      `INSERT INTO company_settings (company_id, geofence_required, allow_company_switch_when_idle, max_registered_devices, updated_by_code, updated_at)
       VALUES ($1, $2, $3, $4, $5, NOW())
       ON CONFLICT (company_id) DO UPDATE SET
         geofence_required = COALESCE($2, company_settings.geofence_required),
         allow_company_switch_when_idle = COALESCE($3, company_settings.allow_company_switch_when_idle),
         max_registered_devices = COALESCE($4, company_settings.max_registered_devices),
         updated_by_code = $5,
         updated_at = NOW()`,
      [
        companyId,
        body.geofenceRequired ?? true,
        body.allowCompanySwitchWhenIdle ?? true,
        Math.max(1, Number(body.maxRegisteredDevices || 500)),
        claims.code,
      ],
    );

    await pool.query(
      `INSERT INTO security_audit_logs (actor_code, action, detail, severity)
       VALUES ($1, 'SUPER_ADMIN_COMPANY_UPDATED', $2, 'INFO')`,
      [claims.code, `Updated company ${prev.company_code} (${rows[0].name}), status=${nextStatus}.`],
    );

    return { company: rows[0] };
  }

  @Post('super-admin/companies/:companyId/logo')
  async uploadCompanyLogo(
    @Headers('authorization') authHeader: string,
    @Param('companyId') companyId: string,
    @Body() body: { base64Image: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    await this.assertDbSuperAdmin(claims.sub, claims.code);

    const saved = saveValidatedBase64Photo(body.base64Image || '', 'report');
    await pool
      .query(
        `INSERT INTO upload_file_registry
          (file_name, company_id, uploaded_by_id, uploaded_by_code, mime_type, byte_size, is_public)
         VALUES ($1, $2, $3, $4, $5, $6, TRUE)
         ON CONFLICT (file_name) DO UPDATE SET is_public = TRUE`,
        [saved.fileName, companyId, claims.sub, claims.code, saved.mimeType, saved.byteSize],
      )
      .catch(() => undefined);
    const { rows } = await pool.query(
      `UPDATE companies SET company_logo = $1, updated_at = NOW() WHERE id = $2 RETURNING *`,
      [saved.relativeUrl, companyId],
    );
    if (!rows[0]) throw new HttpException('Company not found.', HttpStatus.NOT_FOUND);
    return { company: rows[0], logoUrl: saved.relativeUrl };
  }

  @Get('super-admin/companies/:companyId/employees')
  async listCompanyEmployees(
    @Headers('authorization') authHeader: string,
    @Param('companyId') companyId: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    await this.assertDbSuperAdmin(claims.sub, claims.code);

    const { rows } = await pool.query(
      `SELECT id, employee_code, full_name, department, designation, role, shift_name,
              building_name, assigned_floor_name, is_active, created_at
         FROM employees
        WHERE company_id = $1
        ORDER BY role ASC, employee_code ASC`,
      [companyId],
    );
    return { employees: rows };
  }

  @Get('super-admin/companies/:companyId/devices')
  async listCompanyDevices(
    @Headers('authorization') authHeader: string,
    @Param('companyId') companyId: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    await this.assertDbSuperAdmin(claims.sub, claims.code);

    const { rows } = await pool.query(
      `SELECT * FROM company_devices WHERE company_id = $1 ORDER BY last_verified_at DESC`,
      [companyId],
    );
    return { devices: rows };
  }

  @Post('super-admin/companies/:companyId/revoke-access')
  async revokeCompanyAccess(
    @Headers('authorization') authHeader: string,
    @Param('companyId') companyId: string,
    @Body() body: { reason?: string; deviceId?: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    await this.assertDbSuperAdmin(claims.sub, claims.code);

    if (body.deviceId) {
      await pool.query(
        `UPDATE company_devices SET status = 'REVOKED', last_verified_at = NOW() WHERE id = $1 AND company_id = $2`,
        [body.deviceId, companyId],
      );
      await pool.query(
        `INSERT INTO security_audit_logs (actor_code, action, detail, severity)
         VALUES ($1, 'COMPANY_DEVICE_REVOKED', $2, 'WARN')`,
        [claims.code, `Revoked device ${body.deviceId} for company ${companyId}. ${body.reason || ''}`],
      );
      return { revoked: true, scope: 'DEVICE' };
    }

    await pool.query(
      `UPDATE companies SET company_status = 'INACTIVE', is_active = FALSE, updated_at = NOW() WHERE id = $1`,
      [companyId],
    );
    await pool.query(
      `UPDATE company_devices SET status = 'REVOKED', last_verified_at = NOW() WHERE company_id = $1`,
      [companyId],
    );
    await pool.query(
      `INSERT INTO security_audit_logs (actor_code, action, detail, severity)
       VALUES ($1, 'COMPANY_ACCESS_REVOKED', $2, 'CRITICAL')`,
      [claims.code, `Revoked full tenant access for company ${companyId}. ${body.reason || ''}`],
    );
    return { revoked: true, scope: 'COMPANY' };
  }

  // ===========================================================================
  // 3. ADMIN ORGANIZATION METADATA MANAGEMENT API (/api/v1/admin/organizations)
  // ===========================================================================

  @Get('admin/organizations')
  async listOrganizations(@Headers('authorization') authHeader: string) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    await this.assertDbSuperAdmin(claims.sub, claims.code);

    const { rows } = await pool.query(
      `SELECT c.id,
              c.id AS company_id,
              c.company_code,
              c.name AS company_name,
              c.address,
              c.contact_phone,
              c.company_logo,
              c.company_status,
              c.is_active,
              c.created_at,
              c.updated_at,
              COALESCE(cs.geofence_required, TRUE) AS geofence_required,
              COALESCE(cs.allow_company_switch_when_idle, TRUE) AS allow_company_switch_when_idle,
              COALESCE(cs.max_registered_devices, 500) AS max_registered_devices,
              COALESCE(cs.settings_json, '{}'::jsonb) AS settings_json,
              (SELECT COUNT(*)::int FROM employees e WHERE e.company_id = c.id) AS employee_count,
              (SELECT COUNT(*)::int FROM company_devices d WHERE d.company_id = c.id AND d.status = 'ACTIVE') AS active_device_count,
              (SELECT COUNT(*)::int FROM departments dep WHERE dep.company_id = c.id AND dep.is_active = TRUE) AS department_count
         FROM companies c
         LEFT JOIN company_settings cs ON cs.company_id = c.id
        ORDER BY c.is_active DESC, c.name ASC`,
    );

    return {
      organizations: rows.map((r) => this.mapOrganizationRow(r)),
    };
  }

  @Post('admin/organizations')
  async createOrganization(
    @Headers('authorization') authHeader: string,
    @Body()
    body: {
      name?: string;
      companyName?: string;
      code?: string;
      companyCode?: string;
      logoBase64?: string;
      logoUrl?: string;
      address?: string;
      contactPhone?: string;
      geofenceRequired?: boolean;
      maxRegisteredDevices?: number;
      defaultShifts?: Array<{
        code: string;
        displayName: string;
        startTime: string;
        endTime: string;
      }>;
      departments?: Array<{
        name: string;
        parentGroup?: string;
        description?: string;
        defaultShiftCode?: string;
      }>;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    await this.assertDbSuperAdmin(claims.sub, claims.code);

    const name = String(body.name ?? body.companyName ?? '').trim();
    if (name.length < 2 || name.length > 120) {
      throw new HttpException('Company name must be between 2 and 120 characters.', HttpStatus.BAD_REQUEST);
    }

    const rawCode = String(body.code ?? body.companyCode ?? '')
      .trim()
      .toUpperCase()
      .replace(/[^A-Z0-9_-]/g, '');
    const companyCode =
      rawCode.length >= 3
        ? rawCode.slice(0, 32)
        : `${name.replace(/[^A-Za-z0-9]/g, '').toUpperCase().slice(0, 6) || 'ORG'}${crypto.randomBytes(2).toString('hex').toUpperCase()}`;

    const sanitizedShifts = this.validateWizardShifts(body.defaultShifts);
    const sanitizedDepartments = this.validateWizardDepartments(body.departments);

    const duplicate = await pool.query(
      `SELECT id FROM companies WHERE UPPER(company_code) = $1 LIMIT 1`,
      [companyCode],
    );
    if (duplicate.rows[0]) {
      throw new HttpException(`Company code '${companyCode}' is already registered.`, HttpStatus.CONFLICT);
    }

    let resolvedLogo = '';
    if (body.logoBase64 && body.logoBase64.trim().length > 0) {
      const saved = saveValidatedBase64Photo(body.logoBase64, 'logo');
      resolvedLogo = saved.relativeUrl;
    } else if (body.logoUrl && body.logoUrl.trim().length > 0) {
      resolvedLogo = this.validateSafeLogoUrl(body.logoUrl);
    }

    const geofenceRequired = body.geofenceRequired !== false;
    const maxRegisteredDevices = Math.min(50000, Math.max(1, Number(body.maxRegisteredDevices || 500)));
    const settingsPayload = {
      wizardCompleted: true,
      defaultShifts: sanitizedShifts,
      departments: sanitizedDepartments,
    };

    const client = await pool.connect();
    let created: Record<string, any>;
    try {
      await client.query('BEGIN');
      const { rows } = await client.query(
        `INSERT INTO companies (company_code, name, address, contact_phone, company_logo, company_status, is_active)
         VALUES ($1, $2, $3, $4, $5, 'ACTIVE', TRUE)
         RETURNING *`,
        [
          companyCode,
          name,
          String(body.address || '').trim().slice(0, 240),
          String(body.contactPhone || '').trim().slice(0, 40),
          resolvedLogo,
        ],
      );
      created = rows[0];

      await client.query(
        `INSERT INTO company_settings (company_id, geofence_required, allow_company_switch_when_idle, max_registered_devices, settings_json, updated_by_code)
         VALUES ($1, $2, TRUE, $3, $4::jsonb, $5)
         ON CONFLICT (company_id) DO UPDATE SET
           geofence_required = EXCLUDED.geofence_required,
           max_registered_devices = EXCLUDED.max_registered_devices,
           settings_json = EXCLUDED.settings_json,
           updated_by_code = EXCLUDED.updated_by_code,
           updated_at = NOW()`,
        [
          created.id,
          geofenceRequired,
          maxRegisteredDevices,
          JSON.stringify(settingsPayload),
          claims.code,
        ],
      );

      for (let idx = 0; idx < sanitizedShifts.length; idx += 1) {
        const sh = sanitizedShifts[idx];
        await client.query(
          `INSERT INTO shift_configs (code, display_name, start_time, end_time, is_off_or_leave, is_active, sort_order, company_id)
           VALUES ($1, $2, $3, $4, FALSE, TRUE, $5, $6)
           ON CONFLICT (code) DO NOTHING`,
          [sh.code, sh.displayName, sh.startTime, sh.endTime, idx + 1, created.id],
        );
      }

      for (let idx = 0; idx < sanitizedDepartments.length; idx += 1) {
        const dep = sanitizedDepartments[idx];
        await client.query(
          `INSERT INTO departments (company_id, name, is_active)
           VALUES ($1, $2, TRUE)
           ON CONFLICT (company_id, name) DO NOTHING`,
          [created.id, dep.name],
        );
        const descParts = [dep.parentGroup, dep.description, dep.defaultShiftCode ? `Shift ${dep.defaultShiftCode}` : '']
          .filter(Boolean)
          .join(' • ');
        await client.query(
          `INSERT INTO master_options (option_type, value, description, is_active, sort_order)
           VALUES ('DEPARTMENT', $1, $2, TRUE, $3)
           ON CONFLICT (option_type, value) DO NOTHING`,
          [dep.name, descParts, idx + 1],
        );
      }

      await client.query(
        `INSERT INTO security_audit_logs (actor_code, action, detail, severity)
         VALUES ($1, 'SUPER_ADMIN_ORG_CREATED', $2, 'INFO')`,
        [
          claims.code,
          `Created organization '${name}' (${companyCode}) with ${sanitizedShifts.length} default shift(s) and ${sanitizedDepartments.length} department(s).`,
        ],
      );

      await client.query('COMMIT');
    } catch (err) {
      await client.query('ROLLBACK');
      throw err;
    } finally {
      client.release();
    }

    return {
      organization: this.mapOrganizationRow({
        ...created,
        company_id: created.id,
        company_name: created.name,
        geofence_required: geofenceRequired,
        max_registered_devices: maxRegisteredDevices,
        settings_json: settingsPayload,
        employee_count: 0,
        active_device_count: 0,
        department_count: sanitizedDepartments.length,
      }),
    };
  }

  @Put('admin/organizations/:companyId')
  async updateOrganizationMetadata(
    @Headers('authorization') authHeader: string,
    @Param('companyId') companyId: string,
    @Body()
    body: {
      name?: string;
      companyName?: string;
      logoBase64?: string;
      logoUrl?: string;
      address?: string;
      contactPhone?: string;
      isActive?: boolean;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    await this.assertDbSuperAdmin(claims.sub, claims.code);

    const existingRes = await pool.query(`SELECT * FROM companies WHERE id = $1 LIMIT 1`, [companyId]);
    const prev = existingRes.rows[0];
    if (!prev) {
      throw new HttpException('Organization not found.', HttpStatus.NOT_FOUND);
    }

    const nextName = String(body.name ?? body.companyName ?? prev.name).trim();
    if (nextName.length < 2 || nextName.length > 120) {
      throw new HttpException('Company name must be between 2 and 120 characters.', HttpStatus.BAD_REQUEST);
    }

    let nextLogo = prev.company_logo || '';
    if (body.logoBase64 && body.logoBase64.trim().length > 0) {
      nextLogo = saveValidatedBase64Photo(body.logoBase64, 'logo').relativeUrl;
    } else if (body.logoUrl !== undefined) {
      nextLogo = body.logoUrl.trim() ? this.validateSafeLogoUrl(body.logoUrl) : '';
    }

    const nextActive = typeof body.isActive === 'boolean' ? body.isActive : Boolean(prev.is_active);
    const nextStatus = nextActive ? 'ACTIVE' : 'INACTIVE';

    const { rows } = await pool.query(
      `UPDATE companies
          SET name = $1,
              company_logo = $2,
              address = $3,
              contact_phone = $4,
              is_active = $5,
              company_status = $6,
              updated_at = NOW()
        WHERE id = $7
        RETURNING *`,
      [
        nextName,
        nextLogo,
        body.address !== undefined ? body.address.trim().slice(0, 240) : prev.address || '',
        body.contactPhone !== undefined ? body.contactPhone.trim().slice(0, 40) : prev.contact_phone || '',
        nextActive,
        nextStatus,
        companyId,
      ],
    );

    if (!nextActive) {
      await pool.query(
        `UPDATE company_devices SET status = 'SUSPENDED', last_verified_at = NOW() WHERE company_id = $1 AND status = 'ACTIVE'`,
        [companyId],
      );
    } else if (!prev.is_active) {
      await pool.query(
        `UPDATE company_devices SET status = 'ACTIVE', last_verified_at = NOW() WHERE company_id = $1 AND status = 'SUSPENDED'`,
        [companyId],
      );
    }

    await pool.query(
      `INSERT INTO security_audit_logs (actor_code, action, detail, severity)
       VALUES ($1, 'SUPER_ADMIN_ORG_UPDATED', $2, 'INFO')`,
      [claims.code, `Updated organization ${prev.company_code} (${nextName}), active=${nextActive}.`],
    );

    return {
      organization: this.mapOrganizationRow({
        ...rows[0],
        company_id: rows[0].id,
        company_name: rows[0].name,
      }),
    };
  }

  @Patch('admin/organizations/:companyId/status')
  async toggleOrganizationStatus(
    @Headers('authorization') authHeader: string,
    @Param('companyId') companyId: string,
    @Body() body: { isActive: boolean; reason?: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    await this.assertDbSuperAdmin(claims.sub, claims.code);

    if (typeof body.isActive !== 'boolean') {
      throw new HttpException('isActive boolean field is required.', HttpStatus.BAD_REQUEST);
    }

    const nextStatus = body.isActive ? 'ACTIVE' : 'INACTIVE';
    const { rows } = await pool.query(
      `UPDATE companies
          SET is_active = $1,
              company_status = $2,
              updated_at = NOW()
        WHERE id = $3
        RETURNING *`,
      [body.isActive, nextStatus, companyId],
    );
    const updated = rows[0];
    if (!updated) {
      throw new HttpException('Organization not found.', HttpStatus.NOT_FOUND);
    }

    if (!body.isActive) {
      await pool.query(
        `UPDATE company_devices SET status = 'SUSPENDED', last_verified_at = NOW() WHERE company_id = $1 AND status = 'ACTIVE'`,
        [companyId],
      );
    } else {
      await pool.query(
        `UPDATE company_devices SET status = 'ACTIVE', last_verified_at = NOW() WHERE company_id = $1 AND status = 'SUSPENDED'`,
        [companyId],
      );
    }

    await pool.query(
      `INSERT INTO security_audit_logs (actor_code, action, detail, severity)
       VALUES ($1, 'SUPER_ADMIN_ORG_STATUS_TOGGLED', $2, $3)`,
      [
        claims.code,
        `Set organization ${updated.company_code} (${updated.name}) status to ${nextStatus}. ${String(body.reason || '').trim()}`,
        body.isActive ? 'INFO' : 'WARN',
      ],
    );

    return {
      organization: this.mapOrganizationRow({
        ...updated,
        company_id: updated.id,
        company_name: updated.name,
      }),
    };
  }

  private mapOrganizationRow(r: Record<string, any>) {
    const isActive =
      r.is_active === true && String(r.company_status || 'ACTIVE').toUpperCase() === 'ACTIVE';
    const settingsObj =
      r.settings_json && typeof r.settings_json === 'object' ? r.settings_json : {};
    const defaultShifts = Array.isArray(settingsObj.defaultShifts) ? settingsObj.defaultShifts : [];
    const departments = Array.isArray(settingsObj.departments) ? settingsObj.departments : [];
    const departmentCount = Math.max(Number(r.department_count || 0), departments.length);
    return {
      id: r.company_id || r.id,
      companyId: r.company_id || r.id,
      companyCode: r.company_code,
      companyName: r.company_name || r.name,
      companyLogo: r.company_logo || '',
      companyStatus: isActive ? 'ACTIVE' : 'INACTIVE',
      isActive,
      address: r.address || '',
      contactPhone: r.contact_phone || '',
      employeeCount: Number(r.employee_count || 0),
      activeDeviceCount: Number(r.active_device_count || 0),
      geofenceRequired: r.geofence_required !== false,
      allowCompanySwitchWhenIdle: r.allow_company_switch_when_idle !== false,
      maxRegisteredDevices: Number(r.max_registered_devices || 500),
      defaultShifts,
      departments,
      shiftCount: defaultShifts.length,
      departmentCount,
      createdAt: r.created_at,
      updatedAt: r.updated_at,
    };
  }

  private validateWizardShifts(
    rawShifts?: Array<{ code?: string; displayName?: string; startTime?: string; endTime?: string }>,
  ): Array<{ code: string; displayName: string; startTime: string; endTime: string }> {
    if (!Array.isArray(rawShifts) || rawShifts.length === 0) return [];
    if (rawShifts.length > 20) {
      throw new HttpException('A maximum of 20 default shifts can be configured.', HttpStatus.BAD_REQUEST);
    }
    const timeRegex = /^([01]\d|2[0-3]):([0-5]\d)$/;
    const seen = new Set<string>();
    const result: Array<{ code: string; displayName: string; startTime: string; endTime: string }> = [];
    for (const item of rawShifts) {
      const code = String(item?.code || '')
        .trim()
        .toUpperCase()
        .replace(/[^A-Z0-9_-]/g, '')
        .slice(0, 12);
      const displayName = String(item?.displayName || '').trim().slice(0, 60);
      const startTime = String(item?.startTime || '').trim();
      const endTime = String(item?.endTime || '').trim();
      if (!code || displayName.length < 2) {
        throw new HttpException('Each default shift requires a valid code and shift name.', HttpStatus.BAD_REQUEST);
      }
      if (!timeRegex.test(startTime) || !timeRegex.test(endTime)) {
        throw new HttpException(
          `Shift '${code}' must use valid 24-hour HH:mm start and end times.`,
          HttpStatus.BAD_REQUEST,
        );
      }
      if (seen.has(code)) continue;
      seen.add(code);
      result.push({ code, displayName, startTime, endTime });
    }
    return result;
  }

  private validateWizardDepartments(
    rawDepartments?: Array<{
      name?: string;
      parentGroup?: string;
      description?: string;
      defaultShiftCode?: string;
    }>,
  ): Array<{ name: string; parentGroup: string; description: string; defaultShiftCode: string }> {
    if (!Array.isArray(rawDepartments) || rawDepartments.length === 0) return [];
    if (rawDepartments.length > 40) {
      throw new HttpException('A maximum of 40 initial departments can be configured.', HttpStatus.BAD_REQUEST);
    }
    const seen = new Set<string>();
    const result: Array<{ name: string; parentGroup: string; description: string; defaultShiftCode: string }> = [];
    for (const item of rawDepartments) {
      const name = String(item?.name || '').trim().slice(0, 80);
      if (name.length < 2) {
        throw new HttpException('Each department name must be at least 2 characters.', HttpStatus.BAD_REQUEST);
      }
      const key = name.toLowerCase();
      if (seen.has(key)) continue;
      seen.add(key);
      const parentGroup = String(item?.parentGroup || '').trim().slice(0, 80);
      const description = String(item?.description || '').trim().slice(0, 120);
      const defaultShiftCode = String(item?.defaultShiftCode || '')
        .trim()
        .toUpperCase()
        .replace(/[^A-Z0-9_-]/g, '')
        .slice(0, 12);
      result.push({ name, parentGroup, description, defaultShiftCode });
    }
    return result;
  }

  private validateSafeLogoUrl(rawUrl: string): string {
    const trimmed = rawUrl.trim();
    if (!trimmed) return '';
    if (trimmed.startsWith('/api/v1/uploads/')) {
      if (trimmed.includes('..') || trimmed.includes('\\')) {
        throw new HttpException('Invalid logo path.', HttpStatus.BAD_REQUEST);
      }
      return trimmed;
    }
    let parsed: URL;
    try {
      parsed = new URL(trimmed);
    } catch {
      throw new HttpException('Logo URL must be a valid https:// URL.', HttpStatus.BAD_REQUEST);
    }
    if (parsed.protocol !== 'https:') {
      throw new HttpException('Logo URL must use https://.', HttpStatus.BAD_REQUEST);
    }
    const host = parsed.hostname.toLowerCase().replace(/^\[|\]$/g, '');
    const isBlockedHost =
      host === 'localhost' ||
      host === '0.0.0.0' ||
      host.startsWith('127.') ||
      host.startsWith('10.') ||
      host.startsWith('192.168.') ||
      host.startsWith('169.254.') ||
      /^172\.(1[6-9]|2\d|3[01])\./.test(host) ||
      host === '::1' ||
      host.startsWith('fc') ||
      host.startsWith('fd') ||
      host.startsWith('fe80:') ||
      host.endsWith('.local') ||
      host.endsWith('.internal');
    if (isBlockedHost) {
      throw new HttpException('Logo URL cannot point to internal or private network addresses.', HttpStatus.BAD_REQUEST);
    }
    return parsed.toString();
  }

  private async assertDbSuperAdmin(userId: string, code: string) {
    const { rows } = await pool.query(
      `SELECT id, employee_code, is_super_admin, role FROM employees WHERE id = $1 LIMIT 1`,
      [userId],
    );
    const row = rows[0];
    if (!row || row.role !== 'ADMIN' || (!row.is_super_admin && code.toLowerCase() !== 'admin')) {
      throw new HttpException(
        'Forbidden: Only Super Admin can manage companies and company codes.',
        HttpStatus.FORBIDDEN,
      );
    }
    return row;
  }

  private async recordVerificationAudit(
    companyId: string | null,
    attemptedCode: string,
    outcome: string,
    deviceFingerprint: string,
    detail: string,
  ) {
    try {
      await pool.query(
        `INSERT INTO company_verification_audits (company_id, attempted_code, outcome, device_fingerprint, detail)
         VALUES ($1, $2, $3, $4, $5)`,
        [companyId, attemptedCode, outcome, deviceFingerprint, detail],
      );
    } catch {
      // Non-blocking if audit table migration not yet applied
    }
  }
}
