import {
  Body,
  Controller,
  Delete,
  Get,
  Headers,
  HttpException,
  HttpStatus,
  Param,
  Patch,
  Post,
  Put,
  Query,
} from '@nestjs/common';
import { Pool } from 'pg';
import {
  assertFivePointAccess,
  assertPermission,
  assertTenantScope,
  requireRoles,
  requireSuperAdminClaim,
  SessionClaims,
  verifyBearerToken,
} from './security.util';

const pool = new Pool({
  connectionString: process.env.DATABASE_URL,
});

const VALID_AREA_TYPES = new Set([
  'WORKSTATION_ZONE',
  'PANTRY_WING',
  'RESTROOM_WING',
  'OTHER_OPERATIONAL_AREA',
]);
const VALID_GENDER_SCOPES = new Set(['GENERAL', 'MALE', 'FEMALE', 'INCLUSIVE']);
const VALID_SUPERVISOR_STATUSES = new Set([
  'NOT_REPORTED',
  'ON_DUTY',
  'SHIFT_COMPLETED',
  'ABSENT',
  'APPROVED_LEAVE',
]);

function haversineMeters(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const toRad = (deg: number) => (deg * Math.PI) / 180;
  const r = 6371000;
  const dLat = toRad(lat2 - lat1);
  const dLon = toRad(lon2 - lon1);
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
  return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function parseCsvLines(csvContent: string): string[][] {
  return (csvContent || '')
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter(Boolean)
    .map((line) => line.split(',').map((cell) => cell.trim().replace(/^"|"$/g, '')));
}

async function logFieldAudit(
  claims: SessionClaims,
  companyId: string,
  entityType: string,
  entityId: string,
  action: string,
  fieldName: string,
  oldValue: string,
  newValue: string,
  sourceChannel = 'WEB_ADMIN',
) {
  await pool.query(
    `INSERT INTO field_activity_audits
       (company_id, entity_type, entity_id, action, field_name, old_value, new_value, actor_code, actor_role, source_channel)
     VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10)`,
    [
      companyId,
      entityType,
      entityId,
      action,
      fieldName,
      oldValue,
      newValue,
      claims.code,
      claims.isSuperAdmin ? 'SUPER_ADMIN' : claims.role,
      sourceChannel,
    ],
  );
}

@Controller('api/v1/central')
export class CentralEcosystemController {
  // =========================================================================
  // 1. MULTI-COMPANY FLOOR, ZONE & WING MANAGEMENT + EXCEL IMPORT/EXPORT
  // =========================================================================

  @Get('floor-structures')
  async listFloorStructures(
    @Headers('authorization') authHeader: string | undefined,
    @Query('companyId') companyId?: string,
    @Query('includeInactive') includeInactive = 'false',
  ) {
    const claims = verifyBearerToken(authHeader);
    const scopedCompanyId = assertTenantScope(claims, companyId);
    const showInactive = includeInactive === 'true' && claims.role === 'ADMIN';

    const res = await pool.query(
      `SELECT id, company_id, floor_name, area_name, area_type, gender_scope, sort_order, is_active, updated_by, updated_at
         FROM company_floor_structures
        WHERE company_id = $1
          AND ($2::boolean = TRUE OR is_active = TRUE)
        ORDER BY floor_name ASC, sort_order ASC, area_name ASC`,
      [scopedCompanyId, showInactive],
    );
    return { companyId: scopedCompanyId, structures: res.rows };
  }

  @Post('floor-structures')
  async upsertFloorStructure(
    @Headers('authorization') authHeader: string | undefined,
    @Body()
    body: {
      id?: string;
      companyId?: string;
      floorName: string;
      areaName: string;
      areaType?: string;
      genderScope?: string;
      sortOrder?: number;
      isActive?: boolean;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);

    const companyId = (body.companyId || claims.companyId || 'comp-carelon').trim();
    const floorName = (body.floorName || '').trim();
    const areaName = (body.areaName || '').trim();
    const areaType = (body.areaType || 'WORKSTATION_ZONE').trim().toUpperCase();
    const genderScope = (body.genderScope || 'GENERAL').trim().toUpperCase();

    if (!floorName || !areaName) {
      throw new HttpException('Floor name and area/zone/wing name are required.', HttpStatus.BAD_REQUEST);
    }
    if (!VALID_AREA_TYPES.has(areaType)) {
      throw new HttpException('Invalid areaType.', HttpStatus.BAD_REQUEST);
    }
    if (!VALID_GENDER_SCOPES.has(genderScope)) {
      throw new HttpException('Invalid genderScope.', HttpStatus.BAD_REQUEST);
    }

    if (body.id) {
      const prevRes = await pool.query(
        `SELECT * FROM company_floor_structures WHERE id = $1 AND company_id = $2`,
        [body.id, companyId],
      );
      if (prevRes.rowCount === 0) {
        throw new HttpException('Floor structure record not found.', HttpStatus.NOT_FOUND);
      }
      const prev = prevRes.rows[0];
      const updated = await pool.query(
        `UPDATE company_floor_structures
            SET floor_name = $1, area_name = $2, area_type = $3, gender_scope = $4,
                sort_order = $5, is_active = $6, updated_by = $7, updated_at = NOW()
          WHERE id = $8 AND company_id = $9
          RETURNING *`,
        [
          floorName,
          areaName,
          areaType,
          genderScope,
          Number.isFinite(body.sortOrder) ? body.sortOrder : prev.sort_order,
          body.isActive !== undefined ? Boolean(body.isActive) : prev.is_active,
          claims.code,
          body.id,
          companyId,
        ],
      );
      await logFieldAudit(
        claims,
        companyId,
        'FLOOR_STRUCTURE',
        body.id,
        'UPDATE',
        'area_name',
        `${prev.floor_name} / ${prev.area_name}`,
        `${floorName} / ${areaName} (${areaType}, ${genderScope})`,
      );
      return { structure: updated.rows[0] };
    }

    const inserted = await pool.query(
      `INSERT INTO company_floor_structures
         (company_id, floor_name, area_name, area_type, gender_scope, sort_order, is_active, created_by, updated_by)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $8)
       ON CONFLICT (company_id, floor_name, area_name)
       DO UPDATE SET
         area_type = EXCLUDED.area_type,
         gender_scope = EXCLUDED.gender_scope,
         sort_order = EXCLUDED.sort_order,
         is_active = EXCLUDED.is_active,
         updated_by = EXCLUDED.updated_by,
         updated_at = NOW()
       RETURNING *`,
      [
        companyId,
        floorName,
        areaName,
        areaType,
        genderScope,
        Number.isFinite(body.sortOrder) ? body.sortOrder : 0,
        body.isActive !== undefined ? Boolean(body.isActive) : true,
        claims.code,
      ],
    );
    await logFieldAudit(
      claims,
      companyId,
      'FLOOR_STRUCTURE',
      inserted.rows[0].id,
      'UPSERT',
      'area_name',
      '',
      `${floorName} / ${areaName} (${areaType}, ${genderScope})`,
    );
    return { structure: inserted.rows[0] };
  }

  @Patch('floor-structures/:id/status')
  async toggleFloorStructureStatus(
    @Headers('authorization') authHeader: string | undefined,
    @Param('id') id: string,
    @Body() body: { companyId?: string; isActive: boolean },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);

    const prevRes = await pool.query(`SELECT * FROM company_floor_structures WHERE id = $1`, [id]);
    if (prevRes.rowCount === 0) {
      throw new HttpException('Floor area not found.', HttpStatus.NOT_FOUND);
    }
    const prev = prevRes.rows[0];
    const updated = await pool.query(
      `UPDATE company_floor_structures
          SET is_active = $1, updated_by = $2, updated_at = NOW()
        WHERE id = $3
        RETURNING *`,
      [Boolean(body.isActive), claims.code, id],
    );
    await logFieldAudit(
      claims,
      prev.company_id,
      'FLOOR_STRUCTURE',
      id,
      body.isActive ? 'ACTIVATE' : 'DEACTIVATE',
      'is_active',
      String(prev.is_active),
      String(Boolean(body.isActive)),
    );
    return { structure: updated.rows[0] };
  }

  @Get('floor-structures/excel/template')
  async getFloorStructureExcelTemplate(@Headers('authorization') authHeader: string | undefined) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);
    const headers = ['company_id', 'floor_name', 'area_name', 'area_type', 'gender_scope', 'is_active'];
    const sampleRows = [
      ['comp-carelon', '1st Floor', 'Zone A', 'WORKSTATION_ZONE', 'GENERAL', 'TRUE'],
      ['comp-carelon', '1st Floor', 'North Wing Pantry', 'PANTRY_WING', 'GENERAL', 'TRUE'],
      ['comp-carelon', '1st Floor', 'East Wing Restroom (Female)', 'RESTROOM_WING', 'FEMALE', 'TRUE'],
      ['comp-carelon', '1st Floor', 'East Wing Restroom (Inclusive)', 'RESTROOM_WING', 'INCLUSIVE', 'TRUE'],
    ];
    return {
      fileName: 'kv_workplace_floor_structures_template.csv',
      headers,
      csvContent: [headers.join(','), ...sampleRows.map((r) => r.join(','))].join('\n'),
    };
  }

  @Get('floor-structures/excel/export')
  async exportFloorStructuresExcel(
    @Headers('authorization') authHeader: string | undefined,
    @Query('companyId') companyId?: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);
    const res = companyId
      ? await pool.query(
          `SELECT company_id, floor_name, area_name, area_type, gender_scope, is_active
             FROM company_floor_structures
            WHERE company_id = $1
            ORDER BY company_id, floor_name, sort_order, area_name`,
          [companyId],
        )
      : await pool.query(
          `SELECT company_id, floor_name, area_name, area_type, gender_scope, is_active
             FROM company_floor_structures
            ORDER BY company_id, floor_name, sort_order, area_name`,
        );

    const headers = ['company_id', 'floor_name', 'area_name', 'area_type', 'gender_scope', 'is_active'];
    const escape = (v: unknown) => `"${String(v ?? '').replace(/"/g, '""')}"`;
    const csvLines = [
      headers.join(','),
      ...res.rows.map((r) =>
        [r.company_id, r.floor_name, r.area_name, r.area_type, r.gender_scope, r.is_active ? 'TRUE' : 'FALSE']
          .map(escape)
          .join(','),
      ),
    ];
    return {
      fileName: `kv_floor_structures_${companyId || 'all'}.csv`,
      rowCount: res.rows.length,
      csvContent: csvLines.join('\n'),
    };
  }

  @Post('floor-structures/excel/preview')
  async previewFloorStructuresImport(
    @Headers('authorization') authHeader: string | undefined,
    @Body() body: { csvContent: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);
    const rows = parseCsvLines(body.csvContent);
    if (rows.length < 2) {
      throw new HttpException('CSV must contain a header row and at least one data row.', HttpStatus.BAD_REQUEST);
    }

    const validRows: Array<Record<string, unknown>> = [];
    const errors: Array<{ rowNumber: number; message: string }> = [];
    const duplicates: Array<{ rowNumber: number; key: string }> = [];
    const seen = new Set<string>();

    for (let i = 1; i < rows.length; i++) {
      const [companyId, floorName, areaName, areaTypeRaw, genderRaw, activeRaw] = rows[i];
      const areaType = (areaTypeRaw || 'WORKSTATION_ZONE').toUpperCase();
      const genderScope = (genderRaw || 'GENERAL').toUpperCase();
      const isActive = (activeRaw || 'TRUE').toUpperCase() !== 'FALSE';
      if (!companyId || !floorName || !areaName) {
        errors.push({ rowNumber: i + 1, message: 'company_id, floor_name, and area_name are required.' });
        continue;
      }
      if (!VALID_AREA_TYPES.has(areaType)) {
        errors.push({ rowNumber: i + 1, message: `Invalid area_type '${areaType}'.` });
        continue;
      }
      if (!VALID_GENDER_SCOPES.has(genderScope)) {
        errors.push({ rowNumber: i + 1, message: `Invalid gender_scope '${genderScope}'.` });
        continue;
      }
      const key = `${companyId.toLowerCase()}::${floorName.toLowerCase()}::${areaName.toLowerCase()}`;
      if (seen.has(key)) {
        duplicates.push({ rowNumber: i + 1, key });
        continue;
      }
      seen.add(key);
      validRows.push({ companyId, floorName, areaName, areaType, genderScope, isActive });
    }

    return {
      totalRows: rows.length - 1,
      validCount: validRows.length,
      errorCount: errors.length,
      duplicateCount: duplicates.length,
      validRows,
      errors,
      duplicates,
    };
  }

  @Post('floor-structures/excel/confirm')
  async confirmFloorStructuresImport(
    @Headers('authorization') authHeader: string | undefined,
    @Body() body: { csvContent: string },
  ) {
    const preview = await this.previewFloorStructuresImport(authHeader, body);
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);

    let applied = 0;
    for (const row of preview.validRows) {
      await pool.query(
        `INSERT INTO company_floor_structures
           (company_id, floor_name, area_name, area_type, gender_scope, is_active, created_by, updated_by)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $7)
         ON CONFLICT (company_id, floor_name, area_name)
         DO UPDATE SET
           area_type = EXCLUDED.area_type,
           gender_scope = EXCLUDED.gender_scope,
           is_active = EXCLUDED.is_active,
           updated_by = EXCLUDED.updated_by,
           updated_at = NOW()`,
        [
          row.companyId,
          row.floorName,
          row.areaName,
          row.areaType,
          row.genderScope,
          row.isActive,
          claims.code,
        ],
      );
      applied++;
    }
    await logFieldAudit(
      claims,
      String(preview.validRows[0]?.companyId || 'PLATFORM'),
      'FLOOR_STRUCTURE_BULK_IMPORT',
      'EXCEL_IMPORT',
      'BULK_IMPORT',
      'rows_applied',
      '0',
      String(applied),
    );
    return { applied, errors: preview.errors, duplicates: preview.duplicates };
  }

  // =========================================================================
  // 2. MULTI-SHIFT-MOBILE MANAGEMENT (PRIORITY 1 ALWAYS FIRST)
  // =========================================================================

  @Get('shift-mobiles')
  async listShiftMobiles(
    @Headers('authorization') authHeader: string | undefined,
    @Query('companyId') companyId?: string,
    @Query('includeInactive') includeInactive = 'false',
  ) {
    const claims = verifyBearerToken(authHeader);
    const scopedCompanyId = assertTenantScope(claims, companyId);
    const showInactive = includeInactive === 'true' && claims.role === 'ADMIN';

    const res = await pool.query(
      `SELECT id, company_id, label, phone_number, shift_name, shift_window, priority_order, operational_purpose, is_active, updated_by, updated_at
         FROM company_shift_mobiles
        WHERE company_id = $1
          AND ($2::boolean = TRUE OR is_active = TRUE)
        ORDER BY priority_order ASC, created_at ASC`,
      [scopedCompanyId, showInactive],
    );
    return { companyId: scopedCompanyId, shiftMobiles: res.rows };
  }

  @Post('shift-mobiles')
  async upsertShiftMobile(
    @Headers('authorization') authHeader: string | undefined,
    @Body()
    body: {
      id?: string;
      companyId?: string;
      label: string;
      phoneNumber: string;
      shiftName?: string;
      shiftWindow?: string;
      priorityOrder?: number;
      operationalPurpose?: string;
      isActive?: boolean;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    const scopedCompanyId = assertFivePointAccess(claims, {
      allowedRoles: ['ADMIN'],
      targetCompanyId: body.companyId,
      requiredPermission: 'SHIFTS_MANAGE',
    });

    const label = (body.label || '').trim();
    const phoneNumber = (body.phoneNumber || '').trim();
    if (!label || phoneNumber.replace(/\D/g, '').length < 5) {
      throw new HttpException('Shift Mobile label and valid phone number are required.', HttpStatus.BAD_REQUEST);
    }

    if (body.id) {
      const prevRes = await pool.query(
        `SELECT * FROM company_shift_mobiles WHERE id = $1 AND company_id = $2`,
        [body.id, scopedCompanyId],
      );
      if (prevRes.rowCount === 0) {
        throw new HttpException('Shift Mobile not found for company.', HttpStatus.NOT_FOUND);
      }
      const prev = prevRes.rows[0];
      const updated = await pool.query(
        `UPDATE company_shift_mobiles
            SET label = $1, phone_number = $2, shift_name = $3, shift_window = $4,
                priority_order = $5, operational_purpose = $6, is_active = $7,
                updated_by = $8, updated_at = NOW()
          WHERE id = $9 AND company_id = $10
          RETURNING *`,
        [
          label,
          phoneNumber,
          (body.shiftName || prev.shift_name).trim(),
          (body.shiftWindow || prev.shift_window).trim(),
          Math.max(1, Number(body.priorityOrder ?? prev.priority_order)),
          (body.operationalPurpose || prev.operational_purpose).trim(),
          body.isActive !== undefined ? Boolean(body.isActive) : prev.is_active,
          claims.code,
          body.id,
          scopedCompanyId,
        ],
      );
      await logFieldAudit(
        claims,
        scopedCompanyId,
        'SHIFT_MOBILE',
        body.id,
        'UPDATE',
        'phone_number',
        `${prev.label} (${prev.phone_number}) #${prev.priority_order}`,
        `${label} (${phoneNumber}) #${updated.rows[0].priority_order}`,
      );
      return { shiftMobile: updated.rows[0] };
    }

    const inserted = await pool.query(
      `INSERT INTO company_shift_mobiles
         (company_id, label, phone_number, shift_name, shift_window, priority_order, operational_purpose, is_active, created_by, updated_by)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $9)
       RETURNING *`,
      [
        scopedCompanyId,
        label,
        phoneNumber,
        (body.shiftName || '1st Shift').trim(),
        (body.shiftWindow || '06:00 – 14:00').trim(),
        Math.max(1, Number(body.priorityOrder ?? 1)),
        (body.operationalPurpose || 'Shift Operations Desk').trim(),
        body.isActive !== undefined ? Boolean(body.isActive) : true,
        claims.code,
      ],
    );
    await logFieldAudit(
      claims,
      scopedCompanyId,
      'SHIFT_MOBILE',
      inserted.rows[0].id,
      'CREATE',
      'phone_number',
      '',
      `${label} (${phoneNumber}) #${inserted.rows[0].priority_order}`,
    );
    return { shiftMobile: inserted.rows[0] };
  }

  @Delete('shift-mobiles/:id')
  async deleteShiftMobile(
    @Headers('authorization') authHeader: string | undefined,
    @Param('id') id: string,
    @Query('companyId') companyId?: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    const scopedCompanyId = assertFivePointAccess(claims, {
      allowedRoles: ['ADMIN'],
      targetCompanyId: companyId,
      requiredPermission: 'SHIFTS_MANAGE',
    });

    const prevRes = await pool.query(
      `SELECT * FROM company_shift_mobiles WHERE id = $1 AND company_id = $2`,
      [id, scopedCompanyId],
    );
    if (prevRes.rowCount === 0) {
      throw new HttpException('Shift Mobile not found.', HttpStatus.NOT_FOUND);
    }
    await pool.query(`DELETE FROM company_shift_mobiles WHERE id = $1 AND company_id = $2`, [id, scopedCompanyId]);
    await logFieldAudit(
      claims,
      scopedCompanyId,
      'SHIFT_MOBILE',
      id,
      'DELETE',
      'phone_number',
      `${prevRes.rows[0].label} (${prevRes.rows[0].phone_number})`,
      'DELETED',
    );
    return { deleted: true, id };
  }

  // =========================================================================
  // 3. CAMPUS GEOFENCE CONFIGURATION & FAIL-CLOSED VALIDATION (PART 4)
  // =========================================================================

  @Get('campus-geofence')
  async getCampusGeofence(
    @Headers('authorization') authHeader: string | undefined,
    @Query('companyId') companyId?: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    const scopedCompanyId = assertTenantScope(claims, companyId);
    const res = await pool.query(
      `SELECT * FROM company_campus_geofences WHERE company_id = $1 LIMIT 1`,
      [scopedCompanyId],
    );
    return { companyId: scopedCompanyId, geofence: res.rows[0] || null };
  }

  @Put('campus-geofence')
  async saveCampusGeofence(
    @Headers('authorization') authHeader: string | undefined,
    @Body()
    body: {
      companyId?: string;
      siteName: string;
      address?: string;
      latitude: number;
      longitude: number;
      radiusMeters: number;
      maxAccuracyMeters?: number;
      blockMockLocations?: boolean;
      enforceOnShiftLogin?: boolean;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);
    const companyId = (body.companyId || claims.companyId || 'comp-carelon').trim();

    if (
      !Number.isFinite(body.latitude) ||
      !Number.isFinite(body.longitude) ||
      body.latitude < -90 ||
      body.latitude > 90 ||
      body.longitude < -180 ||
      body.longitude > 180 ||
      !Number.isFinite(body.radiusMeters) ||
      body.radiusMeters < 20
    ) {
      throw new HttpException('Valid campus coordinates and radius (>= 20m) are required.', HttpStatus.BAD_REQUEST);
    }

    const res = await pool.query(
      `INSERT INTO company_campus_geofences
         (company_id, site_name, address, latitude, longitude, radius_meters, max_accuracy_meters, block_mock_locations, enforce_on_shift_login, is_active, updated_by, updated_at)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, TRUE, $10, NOW())
       ON CONFLICT (company_id)
       DO UPDATE SET
         site_name = EXCLUDED.site_name,
         address = EXCLUDED.address,
         latitude = EXCLUDED.latitude,
         longitude = EXCLUDED.longitude,
         radius_meters = EXCLUDED.radius_meters,
         max_accuracy_meters = EXCLUDED.max_accuracy_meters,
         block_mock_locations = EXCLUDED.block_mock_locations,
         enforce_on_shift_login = EXCLUDED.enforce_on_shift_login,
         is_active = TRUE,
         updated_by = EXCLUDED.updated_by,
         updated_at = NOW()
       RETURNING *`,
      [
        companyId,
        (body.siteName || 'Authorized Campus').trim(),
        (body.address || 'Authorized Campus Perimeter').trim(),
        body.latitude,
        body.longitude,
        body.radiusMeters,
        body.maxAccuracyMeters ?? 85.0,
        body.blockMockLocations !== false,
        body.enforceOnShiftLogin !== false,
        claims.code,
      ],
    );
    await logFieldAudit(
      claims,
      companyId,
      'CAMPUS_GEOFENCE',
      res.rows[0].id,
      'UPDATE',
      'perimeter',
      '',
      `${body.siteName} (${body.latitude}, ${body.longitude}, ${body.radiusMeters}m)`,
    );
    return { geofence: res.rows[0] };
  }

  @Post('campus-geofence/validate')
  async validateCampusShiftLogin(
    @Headers('authorization') authHeader: string | undefined,
    @Body()
    body: {
      companyId?: string;
      latitude?: number | null;
      longitude?: number | null;
      accuracyMeters?: number | null;
      isMock?: boolean;
      gpsEnabled?: boolean;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    const scopedCompanyId = assertTenantScope(claims, body.companyId);

    const geoRes = await pool.query(
      `SELECT * FROM company_campus_geofences WHERE company_id = $1 AND is_active = TRUE LIMIT 1`,
      [scopedCompanyId],
    );
    const site = geoRes.rows[0];
    if (!site) {
      return {
        allowed: false,
        reasonCode: 'GEOFENCE_UNCONFIGURED',
        message: 'Authorized campus boundary is not configured. Contact your administrator.',
      };
    }
    if (body.gpsEnabled === false) {
      return {
        allowed: false,
        reasonCode: 'GPS_DISABLED',
        message: 'Location services (GPS) are turned off. Enable GPS inside the campus to start your shift.',
      };
    }
    if (body.isMock && site.block_mock_locations) {
      return {
        allowed: false,
        reasonCode: 'MOCK_LOCATION_DETECTED',
        message: 'Mock or spoofed location detected. Shift login is blocked.',
      };
    }
    if (!Number.isFinite(body.latitude) || !Number.isFinite(body.longitude)) {
      return {
        allowed: false,
        reasonCode: 'LOCATION_UNAVAILABLE',
        message: 'Current campus location could not be verified. Move to an open area and try again.',
      };
    }
    if (
      body.accuracyMeters !== undefined &&
      body.accuracyMeters !== null &&
      body.accuracyMeters > Number(site.max_accuracy_meters)
    ) {
      return {
        allowed: false,
        reasonCode: 'GPS_INACCURATE',
        message: `GPS accuracy (${Math.round(body.accuracyMeters)}m) is too low for campus verification.`,
      };
    }

    const distance = haversineMeters(
      Number(body.latitude),
      Number(body.longitude),
      Number(site.latitude),
      Number(site.longitude),
    );
    if (distance > Number(site.radius_meters)) {
      return {
        allowed: false,
        reasonCode: 'OUTSIDE_CAMPUS',
        distanceMeters: Math.round(distance),
        radiusMeters: Number(site.radius_meters),
        message:
          'You are currently outside the authorized campus area. Shift login is available only when you are inside the campus.',
      };
    }
    return {
      allowed: true,
      distanceMeters: Math.round(distance),
      siteName: site.site_name,
      message: `Verified inside ${site.site_name}.`,
    };
  }

  // =========================================================================
  // 4. SUPERVISOR SHIFT REPORTING SYSTEM & LIVE DUTY BOARD (PARTS 6 & 9)
  // =========================================================================

  @Post('supervisor-shift-reports')
  async reportSupervisorDuty(
    @Headers('authorization') authHeader: string | undefined,
    @Body()
    body: {
      companyId?: string;
      supervisorId?: string;
      supervisorCode?: string;
      supervisorName?: string;
      supervisorGender?: string;
      phoneNumber?: string;
      shiftDate?: string;
      shiftName: string;
      remarks?: string;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['SUPERVISOR', 'ADMIN']);
    const scopedCompanyId = assertTenantScope(claims, body.companyId);

    const shiftDate = (body.shiftDate || new Date().toISOString().slice(0, 10)).trim();
    const shiftName = (body.shiftName || '1st Shift').trim();
    const supervisorId = claims.role === 'SUPERVISOR' ? claims.sub : (body.supervisorId || claims.sub);
    const supervisorCode = claims.role === 'SUPERVISOR' ? claims.code : (body.supervisorCode || claims.code);
    const supervisorName = (body.supervisorName || claims.code).trim();
    const supervisorGender = (body.supervisorGender || 'MALE').trim().toUpperCase();

    // Prevent duplicate active ON_DUTY shift reports
    const existingActive = await pool.query(
      `SELECT id, shift_name FROM supervisor_shift_reports
        WHERE company_id = $1 AND supervisor_id = $2 AND shift_date = $3 AND status = 'ON_DUTY'
        LIMIT 1`,
      [scopedCompanyId, supervisorId, shiftDate],
    );
    if ((existingActive.rowCount || 0) > 0) {
      throw new HttpException(
        `Already reported On Duty for ${existingActive.rows[0].shift_name}. Complete current shift before reporting again.`,
        HttpStatus.CONFLICT,
      );
    }

    // If supervisor already has a scheduled NOT_REPORTED row for today, promote it cleanly to ON_DUTY
    // so the Live Duty Board never displays the same supervisor in both On Duty and Upcoming Expected.
    const existingScheduled = await pool.query(
      `SELECT id FROM supervisor_shift_reports
        WHERE company_id = $1 AND supervisor_id = $2 AND shift_date = $3 AND status = 'NOT_REPORTED'
        ORDER BY updated_at DESC
        LIMIT 1`,
      [scopedCompanyId, supervisorId, shiftDate],
    );

    const inserted =
      (existingScheduled.rowCount || 0) > 0
        ? await pool.query(
            `UPDATE supervisor_shift_reports
                SET shift_name = $1,
                    supervisor_name = $2,
                    supervisor_gender = $3,
                    phone_number = CASE WHEN $4 <> '' THEN $4 ELSE phone_number END,
                    status = 'ON_DUTY',
                    confirmed_schedule = TRUE,
                    reported_at = NOW(),
                    remarks = $5,
                    updated_at = NOW()
              WHERE id = $6
              RETURNING *`,
            [
              shiftName,
              supervisorName,
              supervisorGender,
              (body.phoneNumber || '').trim(),
              (body.remarks || '').trim(),
              existingScheduled.rows[0].id,
            ],
          )
        : await pool.query(
            `INSERT INTO supervisor_shift_reports
               (company_id, supervisor_id, supervisor_code, supervisor_name, supervisor_gender, phone_number,
                shift_date, shift_name, status, confirmed_schedule, reported_at, remarks)
             VALUES ($1, $2, $3, $4, $5, $6, $7, $8, 'ON_DUTY', TRUE, NOW(), $9)
             RETURNING *`,
            [
              scopedCompanyId,
              supervisorId,
              supervisorCode,
              supervisorName,
              supervisorGender,
              (body.phoneNumber || '').trim(),
              shiftDate,
              shiftName,
              (body.remarks || '').trim(),
            ],
          );
    await logFieldAudit(
      claims,
      scopedCompanyId,
      'SUPERVISOR_SHIFT_REPORT',
      inserted.rows[0].id,
      'REPORT_ON_DUTY',
      'status',
      'NOT_REPORTED',
      `On Duty – ${shiftName}`,
      claims.role === 'SUPERVISOR' ? 'ANDROID_APP' : 'WEB_ADMIN',
    );
    return { report: inserted.rows[0] };
  }

  @Patch('supervisor-shift-reports/:id/complete')
  async completeSupervisorDuty(
    @Headers('authorization') authHeader: string | undefined,
    @Param('id') id: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['SUPERVISOR', 'ADMIN']);

    const prevRes = await pool.query(`SELECT * FROM supervisor_shift_reports WHERE id = $1`, [id]);
    if (prevRes.rowCount === 0) {
      throw new HttpException('Supervisor shift report not found.', HttpStatus.NOT_FOUND);
    }
    const prev = prevRes.rows[0];
    assertTenantScope(claims, prev.company_id);
    if (claims.role === 'SUPERVISOR' && prev.supervisor_id !== claims.sub) {
      throw new HttpException('Supervisors can only complete their own active shift report.', HttpStatus.FORBIDDEN);
    }

    const updated = await pool.query(
      `UPDATE supervisor_shift_reports
          SET status = 'SHIFT_COMPLETED', completed_at = NOW(), updated_at = NOW()
        WHERE id = $1
        RETURNING *`,
      [id],
    );
    await logFieldAudit(
      claims,
      prev.company_id,
      'SUPERVISOR_SHIFT_REPORT',
      id,
      'COMPLETE_SHIFT',
      'status',
      prev.status,
      'SHIFT_COMPLETED',
    );
    return { report: updated.rows[0] };
  }

  @Patch('supervisor-shift-reports/:id/correct')
  async correctSupervisorDutyReport(
    @Headers('authorization') authHeader: string | undefined,
    @Param('id') id: string,
    @Body() body: { status: string; shiftName?: string; remarks?: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);

    const nextStatus = (body.status || '').trim().toUpperCase();
    if (!VALID_SUPERVISOR_STATUSES.has(nextStatus)) {
      throw new HttpException('Invalid supervisor shift report status.', HttpStatus.BAD_REQUEST);
    }

    const prevRes = await pool.query(`SELECT * FROM supervisor_shift_reports WHERE id = $1`, [id]);
    if (prevRes.rowCount === 0) {
      throw new HttpException('Supervisor shift report not found.', HttpStatus.NOT_FOUND);
    }
    const prev = prevRes.rows[0];
    assertTenantScope(claims, prev.company_id);

    const updated = await pool.query(
      `UPDATE supervisor_shift_reports
          SET status = $1,
              shift_name = $2,
              remarks = $3,
              corrected_by_code = $4,
              updated_at = NOW()
        WHERE id = $5
        RETURNING *`,
      [
        nextStatus,
        (body.shiftName || prev.shift_name).trim(),
        (body.remarks || prev.remarks || '').trim(),
        claims.code,
        id,
      ],
    );
    await logFieldAudit(
      claims,
      prev.company_id,
      'SUPERVISOR_SHIFT_REPORT',
      id,
      'ADMIN_CORRECTION',
      'status',
      `${prev.status} (${prev.shift_name})`,
      `${nextStatus} (${updated.rows[0].shift_name})`,
    );
    return { report: updated.rows[0] };
  }

  @Get('supervisor-shift-board')
  async getSupervisorShiftBoard(
    @Headers('authorization') authHeader: string | undefined,
    @Query('companyId') companyId?: string,
    @Query('shiftDate') shiftDate?: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    const scopedCompanyId = assertTenantScope(claims, companyId);
    const dateKey = (shiftDate || new Date().toISOString().slice(0, 10)).trim();

    const res = await pool.query(
      `SELECT * FROM supervisor_shift_reports
        WHERE company_id = $1 AND shift_date = $2
        ORDER BY reported_at ASC NULLS LAST, supervisor_name ASC`,
      [scopedCompanyId, dateKey],
    );
    const rows = res.rows;
    return {
      companyId: scopedCompanyId,
      shiftDate: dateKey,
      onDuty: rows.filter((r) => r.status === 'ON_DUTY'),
      upcomingExpected: rows.filter((r) => r.status === 'NOT_REPORTED' && r.confirmed_schedule === true),
      notReported: rows.filter((r) => r.status === 'NOT_REPORTED' && r.confirmed_schedule !== true),
      completed: rows.filter((r) => r.status === 'SHIFT_COMPLETED'),
      absentOrLeave: rows.filter((r) => r.status === 'ABSENT' || r.status === 'APPROVED_LEAVE'),
    };
  }

  // =========================================================================
  // 5. ANDROID ZERO-APK CENTRALIZED SYNC BUNDLE, COMPANY THEMES & RBAC MATRIX
  // =========================================================================

  @Get('workplace-theme')
  async getCompanyWorkplaceTheme(
    @Headers('authorization') authHeader: string | undefined,
    @Query('companyId') companyId?: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    const scopedCompanyId = assertTenantScope(claims, companyId);
    const res = await pool.query(
      `SELECT company_id AS "companyId", company_name AS "companyName", active_mode AS "activeMode",
              festival_event_title AS "festivalEventTitle", festival_theme_key AS "festivalThemeKey",
              supervisor_duty_photo_access AS "supervisorDutyPhotoAccess",
              updated_by_code AS "updatedByCode", updated_by_name AS "updatedByName",
              EXTRACT(EPOCH FROM updated_at)::BIGINT * 1000 AS "updatedAt"
         FROM company_workplace_themes
        WHERE company_id = $1
        LIMIT 1`,
      [scopedCompanyId],
    );
    return {
      companyId: scopedCompanyId,
      theme: res.rows[0] || {
        companyId: scopedCompanyId,
        companyName: '',
        activeMode: 'DUTY',
        festivalEventTitle: '',
        festivalThemeKey: 'DEFAULT',
        supervisorDutyPhotoAccess: false,
        updatedByCode: 'SYSTEM',
        updatedByName: 'KV Workplace System',
        updatedAt: Date.now(),
      },
    };
  }

  @Put('workplace-theme')
  async updateCompanyWorkplaceTheme(
    @Headers('authorization') authHeader: string | undefined,
    @Body()
    body: {
      companyId?: string;
      companyName?: string;
      activeMode: 'DUTY' | 'FESTIVAL';
      festivalEventTitle?: string;
      festivalThemeKey?: string;
      supervisorDutyPhotoAccess?: boolean;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    // Strict 5-point check: Admin role + Tenant Company Scope + FESTIVAL_THEME_MANAGE permission
    const scopedCompanyId = assertFivePointAccess(claims, {
      allowedRoles: ['ADMIN'],
      targetCompanyId: body.companyId,
      requiredPermission: 'FESTIVAL_THEME_MANAGE',
    });

    const nextMode = String(body.activeMode || 'DUTY').toUpperCase() === 'FESTIVAL' ? 'FESTIVAL' : 'DUTY';
    const themeKey = (body.festivalThemeKey || (nextMode === 'FESTIVAL' ? 'FESTIVAL_GOLD' : 'DEFAULT')).trim().toUpperCase();
    const title =
      nextMode === 'FESTIVAL'
        ? (body.festivalEventTitle || 'Company Festival Celebration').trim()
        : '';

    const compRes = await pool.query(`SELECT name FROM companies WHERE id = $1 LIMIT 1`, [scopedCompanyId]);
    const companyName = compRes.rows[0]?.name || (body.companyName || scopedCompanyId).trim();

    const saved = await pool.query(
      `INSERT INTO company_workplace_themes
         (company_id, company_name, active_mode, festival_event_title, festival_theme_key,
          supervisor_duty_photo_access, updated_by_code, updated_by_name, updated_at)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8, NOW())
       ON CONFLICT (company_id)
       DO UPDATE SET
         company_name = EXCLUDED.company_name,
         active_mode = EXCLUDED.active_mode,
         festival_event_title = EXCLUDED.festival_event_title,
         festival_theme_key = EXCLUDED.festival_theme_key,
         supervisor_duty_photo_access = COALESCE($6, company_workplace_themes.supervisor_duty_photo_access),
         updated_by_code = EXCLUDED.updated_by_code,
         updated_by_name = EXCLUDED.updated_by_name,
         updated_at = NOW()
       RETURNING company_id AS "companyId", company_name AS "companyName", active_mode AS "activeMode",
                 festival_event_title AS "festivalEventTitle", festival_theme_key AS "festivalThemeKey",
                 supervisor_duty_photo_access AS "supervisorDutyPhotoAccess",
                 updated_by_code AS "updatedByCode", updated_by_name AS "updatedByName",
                 EXTRACT(EPOCH FROM updated_at)::BIGINT * 1000 AS "updatedAt"`,
      [
        scopedCompanyId,
        companyName,
        nextMode,
        title,
        themeKey,
        body.supervisorDutyPhotoAccess ?? false,
        claims.code,
        claims.code,
      ],
    );

    await logFieldAudit(
      claims,
      scopedCompanyId,
      'COMPANY_WORKPLACE_THEME',
      scopedCompanyId,
      'THEME_SYNC_UPDATE',
      'active_mode',
      '',
      `${nextMode} (${themeKey}${title ? `: ${title}` : ''})`,
    );

    return { theme: saved.rows[0] };
  }

  @Post('staff/self-profile')
  async updateStaffSelfPersonalInfo(
    @Headers('authorization') authHeader: string | undefined,
    @Body()
    body: {
      targetEmployeeId?: string;
      employeeCode?: string;
      fullName?: string;
      designation?: string;
      companyId?: string;
      companyName?: string;
      role?: string;
      isSuperAdmin?: boolean;
      emergencyContactName?: string;
      emergencyContactPhone?: string;
      emergencyRelation?: string;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    // Staff cannot modify another employee's record
    if (body.targetEmployeeId && body.targetEmployeeId !== claims.sub) {
      throw new HttpException('Forbidden: employees can only update their own personal details.', HttpStatus.FORBIDDEN);
    }
    // Staff cannot modify protected HR master fields or escalate privileges
    if (
      body.employeeCode !== undefined ||
      body.fullName !== undefined ||
      body.designation !== undefined ||
      body.companyId !== undefined ||
      body.companyName !== undefined ||
      body.role !== undefined ||
      body.isSuperAdmin !== undefined
    ) {
      throw new HttpException(
        'Forbidden: Employee ID, official name, designation, company details, and role cannot be modified by staff.',
        HttpStatus.FORBIDDEN,
      );
    }

    const contactName = (body.emergencyContactName || '').trim();
    const contactPhone = (body.emergencyContactPhone || '').trim();
    const relation = (body.emergencyRelation || 'Emergency Contact').trim();
    if (!contactName || contactPhone.replace(/\D/g, '').length < 7) {
      throw new HttpException('Valid emergency contact name and phone number are required.', HttpStatus.BAD_REQUEST);
    }

    const scopedCompanyId = assertTenantScope(claims);
    await logFieldAudit(
      claims,
      scopedCompanyId || 'PLATFORM',
      'STAFF_PERSONAL_PROFILE',
      claims.sub,
      'SELF_EMERGENCY_CONTACT_UPDATE',
      'emergency_contact',
      '',
      `${contactName} (${relation}) • ${contactPhone}`,
      'ANDROID_APP',
    );
    return {
      updated: true,
      employeeId: claims.sub,
      emergencyContactName: contactName,
      emergencyContactPhone: contactPhone,
      emergencyRelation: relation,
    };
  }

  @Get('rbac/access-matrix')
  async getCallerAccessMatrix(@Headers('authorization') authHeader: string | undefined) {
    const claims = verifyBearerToken(authHeader);
    const tier =
      claims.role === 'ADMIN' && claims.isSuperAdmin
        ? 'SUPER_ADMIN'
        : claims.role === 'ADMIN'
          ? 'COMPANY_ADMIN'
          : claims.role === 'SUPERVISOR'
            ? 'SUPERVISOR'
            : 'STAFF';
    return {
      userId: claims.sub,
      code: claims.code,
      role: claims.role,
      controlTier: tier,
      isSuperAdmin: Boolean(claims.isSuperAdmin),
      companyId: claims.companyId || '',
      assignedSite: claims.assignedSite || '',
      permissions: claims.isSuperAdmin ? ['ALL'] : claims.permissions || [],
      capabilities: {
        viewAllCompanies: tier === 'SUPER_ADMIN',
        createCompanies: tier === 'SUPER_ADMIN',
        globalBackendSettings: tier === 'SUPER_ADMIN',
        manageCompanyAdmins: tier === 'SUPER_ADMIN',
        manageOwnCompany: tier === 'SUPER_ADMIN' || tier === 'COMPANY_ADMIN',
        operationalSupervision: tier === 'SUPER_ADMIN' || tier === 'COMPANY_ADMIN' || tier === 'SUPERVISOR',
        personalStaffPortal: true,
      },
    };
  }

  @Get('sync/bundle')
  async getCentralSyncBundle(
    @Headers('authorization') authHeader: string | undefined,
    @Query('companyId') companyId?: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    const scopedCompanyId = assertTenantScope(claims, companyId);
    const today = new Date().toISOString().slice(0, 10);

    const [floorsRes, mobilesRes, supervisorsRes, geoRes, reportsRes, themeRes] = await Promise.all([
      pool.query(
        `SELECT id, company_id AS "companyId", floor_name AS "floorName", area_name AS "areaName",
                area_type AS "areaType", gender_scope AS "genderScope", is_active AS "isActive"
           FROM company_floor_structures
          WHERE company_id = $1 AND is_active = TRUE
          ORDER BY floor_name ASC, sort_order ASC, area_name ASC`,
        [scopedCompanyId],
      ),
      pool.query(
        `SELECT id, company_id AS "companyId", label, phone_number AS "phoneNumber",
                shift_name AS "shiftName", shift_window AS "shiftWindow",
                priority_order AS "priorityOrder", operational_purpose AS "operationalPurpose",
                is_active AS "isActive"
           FROM company_shift_mobiles
          WHERE company_id = $1 AND is_active = TRUE
          ORDER BY priority_order ASC, created_at ASC`,
        [scopedCompanyId],
      ),
      pool.query(
        `SELECT id,
                company_id AS "companyId",
                full_name AS "fullName",
                COALESCE(NULLIF(designation, ''), 'Floor Duty Supervisor') AS "roleTitle",
                COALESCE(NULLIF(department, ''), 'Operations') AS "department",
                COALESCE(contact_number, '') AS "phoneNumber",
                'PRESENT_SHIFT' AS "shiftType",
                COALESCE(NULLIF(shift_name, ''), 'Morning Shift') AS "shiftName",
                '08:00 – 16:00' AS "shiftWindow",
                is_active AS "isActive",
                'SUPERVISOR' AS "contactType",
                COALESCE(NULLIF(gender, ''), 'MALE') AS "supervisorGender",
                1 AS "priorityOrder",
                'On-Duty Floor Supervisor' AS "operationalPurpose",
                EXTRACT(EPOCH FROM updated_at)::BIGINT * 1000 AS "updatedAt"
           FROM employees
          WHERE company_id = $1
            AND role = 'SUPERVISOR'
            AND is_active = TRUE
            AND COALESCE(contact_number, '') <> ''
          ORDER BY full_name ASC`,
        [scopedCompanyId],
      ),
      pool.query(
        `SELECT id, company_id AS "companyId", site_name AS name, address, latitude, longitude,
                radius_meters AS "radiusMeters", max_accuracy_meters AS "maxAccuracyMeters",
                block_mock_locations AS "blockMockLocations", enforce_on_shift_login AS "enforceOnShiftLogin",
                is_active AS "isActive"
           FROM company_campus_geofences
          WHERE company_id = $1 AND is_active = TRUE
          LIMIT 1`,
        [scopedCompanyId],
      ),
      pool.query(
        `SELECT id, company_id AS "companyId", supervisor_id AS "supervisorId",
                supervisor_code AS "supervisorCode", supervisor_name AS "supervisorName",
                supervisor_gender AS "supervisorGender", phone_number AS "phoneNumber",
                shift_date AS "shiftDate", shift_name AS "shiftName", status,
                confirmed_schedule AS "confirmedSchedule",
                EXTRACT(EPOCH FROM reported_at)::BIGINT * 1000 AS "reportedAt",
                EXTRACT(EPOCH FROM completed_at)::BIGINT * 1000 AS "completedAt",
                remarks
           FROM supervisor_shift_reports
          WHERE company_id = $1 AND shift_date = $2
          ORDER BY reported_at ASC NULLS LAST`,
        [scopedCompanyId, today],
      ),
      pool.query(
        `SELECT company_id AS "companyId", company_name AS "companyName", active_mode AS "activeMode",
                festival_event_title AS "festivalEventTitle", festival_theme_key AS "festivalThemeKey",
                supervisor_duty_photo_access AS "supervisorDutyPhotoAccess",
                updated_by_code AS "updatedByCode", updated_by_name AS "updatedByName",
                EXTRACT(EPOCH FROM updated_at)::BIGINT * 1000 AS "updatedAt"
           FROM company_workplace_themes
          WHERE company_id = $1
          LIMIT 1`,
        [scopedCompanyId],
      ),
    ]);

    return {
      companyId: scopedCompanyId,
      syncedAt: Date.now(),
      floorStructures: floorsRes.rows,
      shiftMobiles: mobilesRes.rows,
      supervisors: supervisorsRes.rows,
      campusGeofence: geoRes.rows[0] || null,
      supervisorShiftReports: reportsRes.rows,
      workplaceTheme: themeRes.rows[0] || null,
    };
  }

  @Get('activity-audits')
  async listFieldActivityAudits(
    @Headers('authorization') authHeader: string | undefined,
    @Query('companyId') companyId?: string,
    @Query('limit') limit = '100',
  ) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);
    assertPermission(claims, 'AUDIT_VIEW');
    const safeLimit = Math.min(250, Math.max(10, Number(limit) || 100));

    if (claims.isSuperAdmin && !companyId) {
      const res = await pool.query(
        `SELECT * FROM field_activity_audits ORDER BY created_at DESC LIMIT $1`,
        [safeLimit],
      );
      return { audits: res.rows };
    }
    const scopedCompanyId = assertTenantScope(claims, companyId);
    const res = await pool.query(
      `SELECT * FROM field_activity_audits WHERE company_id = $1 ORDER BY created_at DESC LIMIT $2`,
      [scopedCompanyId, safeLimit],
    );
    return { companyId: scopedCompanyId, audits: res.rows };
  }
}
