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
  Query,
} from '@nestjs/common';
import { Pool } from 'pg';
import { requireRoles, requireSuperAdminClaim, verifyBearerToken } from './security.util';

const pool = new Pool({
  connectionString: process.env.DATABASE_URL,
});

const BACKEND_API_VERSION = process.env.BACKEND_API_VERSION || '1.2.0';
const ADMIN_PORTAL_VERSION = process.env.ADMIN_PORTAL_VERSION || '1.2.0';
const DB_SCHEMA_VERSION = '013';
const DEFAULT_PLAY_STORE_URL =
  'https://play.google.com/store/apps/details?id=com.aistudio.kvworkplace.mrxqzt';

function parseSemVer(version: string): [number, number, number] {
  const cleaned = (version || '0.0.0').trim().replace(/^v/i, '');
  const parts = cleaned.split('.').map((p) => {
    const n = Number(p.replace(/\D.*$/, ''));
    return Number.isFinite(n) && n >= 0 ? n : 0;
  });
  return [parts[0] || 0, parts[1] || 0, parts[2] || 0];
}

export function compareSemVer(a: string, b: string): number {
  const va = parseSemVer(a);
  const vb = parseSemVer(b);
  for (let i = 0; i < 3; i++) {
    if (va[i] !== vb[i]) return va[i] > vb[i] ? 1 : -1;
  }
  return 0;
}

function validateSafeUpdateUrl(rawUrl?: string): string {
  const candidate = (rawUrl || DEFAULT_PLAY_STORE_URL).trim();
  let parsed: URL;
  try {
    parsed = new URL(candidate);
  } catch {
    throw new HttpException(
      'Invalid update URL. Provide a valid HTTPS Google Play or verified enterprise store URL.',
      HttpStatus.BAD_REQUEST,
    );
  }
  if (parsed.protocol !== 'https:') {
    throw new HttpException(
      'Update URL must use HTTPS (no insecure HTTP or file:// links allowed).',
      HttpStatus.BAD_REQUEST,
    );
  }
  if (parsed.pathname.toLowerCase().endsWith('.apk')) {
    throw new HttpException(
      'Direct untrusted .apk downloads are prohibited. Provide a Google Play Store or verified enterprise portal link.',
      HttpStatus.BAD_REQUEST,
    );
  }
  return parsed.toString();
}

function cleanStringList(input: unknown): string[] {
  if (Array.isArray(input)) {
    return input.map((item) => String(item || '').trim()).filter(Boolean);
  }
  if (typeof input === 'string') {
    return input
      .split('\n')
      .map((line) => line.replace(/^[-•*]\s*/, '').trim())
      .filter(Boolean);
  }
  return [];
}

@Controller('api/v1')
export class VersionAndSystemController {
  // =========================================================================
  // 1. MOBILE AUTOMATIC VERSION CHECK (No technical/internal details exposed)
  // =========================================================================

  @Get('app/version-check')
  async checkAppVersion(
    @Query('currentVersion') currentVersion = '1.2.0',
    @Query('deviceModel') deviceModel = 'Android Device',
    @Query('androidVersion') androidVersion = 'Android',
    @Query('currentVersionCode') currentVersionCode?: string,
    @Headers('authorization') authHeader?: string,
  ) {
    const installed = (currentVersion || '1.2.0').trim();
    const installedCode = Number(currentVersionCode || '0') || 0;

    // Optionally record installed version for Admin fleet visibility if authenticated
    if (authHeader?.startsWith('Bearer ')) {
      try {
        const claims = verifyBearerToken(authHeader);
        await pool.query(
          `INSERT INTO device_version_reports
             (employee_id, employee_code, company_id, device_model, android_version, installed_version, last_checked_at)
           VALUES ($1, $2, $3, $4, $5, $6, NOW())
           ON CONFLICT (employee_code, device_model)
           DO UPDATE SET
             company_id = COALESCE(EXCLUDED.company_id, device_version_reports.company_id),
             android_version = EXCLUDED.android_version,
             installed_version = EXCLUDED.installed_version,
             last_checked_at = NOW()`,
          [
            claims.sub,
            claims.code,
            claims.companyId || null,
            deviceModel.slice(0, 110),
            androidVersion.slice(0, 30),
            installed,
          ],
        );
      } catch {
        // Never fail version check on reporting error
      }
    }

    const publishedRes = await pool.query(
      `SELECT id, version_name, version_code, release_date, release_title,
              new_features, bug_fixes, performance_improvements, security_updates,
              update_instructions, update_type, min_supported_version,
              distribution_channel, update_url, publication_status, published_at
       FROM app_versions
       WHERE publication_status = 'PUBLISHED'
       ORDER BY published_at DESC NULLS LAST, created_at DESC`,
    );

    if (publishedRes.rows.length === 0) {
      return {
        installedVersion: installed,
        updateAvailable: false,
        isSupported: true,
        isMandatory: false,
        latestVersion: installed,
        minSupportedVersion: '1.0.0',
        update: null,
      };
    }

    // Pick highest semantic version among published releases
    const sorted = [...publishedRes.rows].sort((a, b) =>
      compareSemVer(b.version_name, a.version_name),
    );
    const latest = sorted[0];

    const newerAvailable =
      compareSemVer(latest.version_name, installed) > 0 ||
      (installedCode > 0 && Number(latest.version_code || 0) > installedCode);
    const belowMinimum = compareSemVer(installed, latest.min_supported_version) < 0;
    const isMandatory = belowMinimum || (newerAvailable && latest.update_type === 'MANDATORY');

    if (!newerAvailable && !belowMinimum) {
      return {
        installedVersion: installed,
        updateAvailable: false,
        isSupported: true,
        isMandatory: false,
        latestVersion: latest.version_name,
        minSupportedVersion: latest.min_supported_version,
        update: null,
      };
    }

    return {
      installedVersion: installed,
      updateAvailable: true,
      isSupported: !belowMinimum,
      isMandatory,
      latestVersion: latest.version_name,
      minSupportedVersion: latest.min_supported_version,
      update: {
        id: latest.id,
        versionName: latest.version_name,
        versionCode: latest.version_code,
        releaseDate: latest.release_date,
        releaseTitle: latest.release_title,
        newFeatures: latest.new_features || [],
        bugFixes: latest.bug_fixes || [],
        performanceImprovements: latest.performance_improvements || [],
        securityUpdates: latest.security_updates || [],
        updateInstructions: latest.update_instructions,
        updateType: isMandatory ? 'MANDATORY' : 'OPTIONAL',
        minSupportedVersion: latest.min_supported_version,
        distributionChannel: latest.distribution_channel,
        updateUrl: latest.update_url,
        publicationStatus: latest.publication_status,
      },
    };
  }

  // =========================================================================
  // 2. ADMIN-ONLY APP VERSION & UPDATE MANAGEMENT
  // =========================================================================

  @Get('admin/app-versions')
  async listAppVersions(@Headers('authorization') authHeader?: string) {
    const claims = verifyBearerToken(authHeader);
    requireRoles(claims, ['ADMIN']);

    const [versionsRes, devicesRes] = await Promise.all([
      pool.query(`SELECT * FROM app_versions ORDER BY created_at DESC`),
      pool.query(
        `SELECT employee_code, device_model, android_version, installed_version, last_checked_at
         FROM device_version_reports
         WHERE ($1::boolean = TRUE OR company_id = $2)
         ORDER BY last_checked_at DESC
         LIMIT 200`,
        [Boolean(claims.isSuperAdmin), claims.companyId || ''],
      ),
    ]);

    return {
      versions: versionsRes.rows,
      installedDevices: devicesRes.rows,
    };
  }

  @Post('admin/app-versions')
  async createAppVersion(
    @Headers('authorization') authHeader: string | undefined,
    @Body()
    body: {
      versionName: string;
      versionCode?: number;
      releaseDate?: string;
      releaseTitle: string;
      newFeatures?: string[] | string;
      bugFixes?: string[] | string;
      performanceImprovements?: string[] | string;
      securityUpdates?: string[] | string;
      updateInstructions?: string;
      updateType?: 'OPTIONAL' | 'MANDATORY';
      minSupportedVersion?: string;
      distributionChannel?: string;
      updateUrl?: string;
      publishImmediately?: boolean;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);

    const versionName = (body.versionName || '').trim();
    const releaseTitle = (body.releaseTitle || '').trim();
    if (!/^\d+\.\d+\.\d+$/.test(versionName)) {
      throw new HttpException(
        'Version number must use Semantic Versioning (e.g. 1.2.0).',
        HttpStatus.BAD_REQUEST,
      );
    }
    if (!releaseTitle) {
      throw new HttpException('Release title is required.', HttpStatus.BAD_REQUEST);
    }

    const minSupported = (body.minSupportedVersion || '1.0.0').trim();
    if (!/^\d+\.\d+\.\d+$/.test(minSupported)) {
      throw new HttpException(
        'Minimum supported version must use Semantic Versioning (e.g. 1.0.0).',
        HttpStatus.BAD_REQUEST,
      );
    }

    const updateType = body.updateType === 'MANDATORY' ? 'MANDATORY' : 'OPTIONAL';
    const safeUrl = validateSafeUpdateUrl(body.updateUrl);
    const status = body.publishImmediately ? 'PUBLISHED' : 'DRAFT';

    const newFeatures = cleanStringList(body.newFeatures);
    const bugFixes = cleanStringList(body.bugFixes);
    const performanceImprovements = cleanStringList(body.performanceImprovements);
    const securityUpdates = cleanStringList(body.securityUpdates);

    const inserted = await pool.query(
      `INSERT INTO app_versions
         (version_name, version_code, release_date, release_title,
          new_features, bug_fixes, performance_improvements, security_updates,
          update_instructions, update_type, min_supported_version,
          distribution_channel, update_url, publication_status,
          published_by_code, published_at)
       VALUES ($1, $2, COALESCE($3::date, CURRENT_DATE), $4,
               $5::jsonb, $6::jsonb, $7::jsonb, $8::jsonb,
               $9, $10, $11, $12, $13, $14,
               $15, CASE WHEN $14 = 'PUBLISHED' THEN NOW() ELSE NULL END)
       RETURNING *`,
      [
        versionName,
        Number(body.versionCode) || 1,
        body.releaseDate || null,
        releaseTitle,
        JSON.stringify(newFeatures),
        JSON.stringify(bugFixes),
        JSON.stringify(performanceImprovements),
        JSON.stringify(securityUpdates),
        (body.updateInstructions || 'Open Google Play Store or your organization managed app store to install the latest verified build.').trim(),
        updateType,
        minSupported,
        (body.distributionChannel || 'GOOGLE_PLAY').trim(),
        safeUrl,
        status,
        body.publishImmediately ? claims.code : null,
      ],
    );

    await this.recordAudit(
      claims.code,
      claims.role,
      body.publishImmediately ? 'PUBLISH_UPDATE' : 'CREATE_VERSION',
      'MOBILE_APP',
      versionName,
      `${releaseTitle} (${updateType}, minSupported=${minSupported})`,
    );

    return inserted.rows[0];
  }

  @Patch('admin/app-versions/:id')
  async updateAppVersion(
    @Headers('authorization') authHeader: string | undefined,
    @Param('id') id: string,
    @Body()
    body: {
      releaseTitle?: string;
      updateType?: 'OPTIONAL' | 'MANDATORY';
      minSupportedVersion?: string;
      updateUrl?: string;
      updateInstructions?: string;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);

    const existing = await pool.query(`SELECT * FROM app_versions WHERE id = $1`, [id]);
    if (existing.rows.length === 0) {
      throw new HttpException('Version record not found.', HttpStatus.NOT_FOUND);
    }
    const row = existing.rows[0];
    const nextUrl = body.updateUrl ? validateSafeUpdateUrl(body.updateUrl) : row.update_url;
    const nextType = body.updateType === 'MANDATORY' ? 'MANDATORY' : body.updateType === 'OPTIONAL' ? 'OPTIONAL' : row.update_type;
    const nextMin = body.minSupportedVersion?.trim() || row.min_supported_version;

    const updated = await pool.query(
      `UPDATE app_versions
       SET release_title = COALESCE($2, release_title),
           update_type = $3,
           min_supported_version = $4,
           update_url = $5,
           update_instructions = COALESCE($6, update_instructions),
           updated_at = NOW()
       WHERE id = $1
       RETURNING *`,
      [id, body.releaseTitle?.trim() || null, nextType, nextMin, nextUrl, body.updateInstructions?.trim() || null],
    );

    await this.recordAudit(
      claims.code,
      claims.role,
      'UPDATE_REQUIREMENTS',
      'MOBILE_APP',
      row.version_name,
      `Updated type=${nextType}, minSupported=${nextMin}`,
    );

    return updated.rows[0];
  }

  @Post('admin/app-versions/:id/publish')
  async publishAppVersion(
    @Headers('authorization') authHeader: string | undefined,
    @Param('id') id: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);

    const res = await pool.query(
      `UPDATE app_versions
       SET publication_status = 'PUBLISHED',
           published_by_code = $2,
           published_at = NOW(),
           updated_at = NOW()
       WHERE id = $1
       RETURNING *`,
      [id, claims.code],
    );
    if (res.rows.length === 0) {
      throw new HttpException('Version record not found.', HttpStatus.NOT_FOUND);
    }

    await this.recordAudit(
      claims.code,
      claims.role,
      'PUBLISH_UPDATE',
      'MOBILE_APP',
      res.rows[0].version_name,
      `Published ${res.rows[0].update_type} update notice: ${res.rows[0].release_title}`,
    );
    return res.rows[0];
  }

  @Post('admin/app-versions/:id/withdraw')
  async withdrawAppVersion(
    @Headers('authorization') authHeader: string | undefined,
    @Param('id') id: string,
  ) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);

    const res = await pool.query(
      `UPDATE app_versions
       SET publication_status = 'WITHDRAWN',
           updated_at = NOW()
       WHERE id = $1
       RETURNING *`,
      [id],
    );
    if (res.rows.length === 0) {
      throw new HttpException('Version record not found.', HttpStatus.NOT_FOUND);
    }

    await this.recordAudit(
      claims.code,
      claims.role,
      'WITHDRAW_UPDATE',
      'MOBILE_APP',
      res.rows[0].version_name,
      `Withdrew update notice ${res.rows[0].version_name}.`,
    );
    return res.rows[0];
  }

  // =========================================================================
  // 3. ADMIN-ONLY SYSTEM INFORMATION, API MANAGEMENT & DEPLOYMENT HISTORY
  //    (Never exposes secret API keys, passwords, or raw tokens!)
  // =========================================================================

  @Get('admin/system-info')
  async getProtectedSystemInfo(@Headers('authorization') authHeader?: string) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);

    await this.recordAudit(
      claims.code,
      claims.role,
      'ACCESS_SYSTEM_INFO',
      'SYSTEM_INFO',
      BACKEND_API_VERSION,
      'Authorized administrator viewed protected System Information & API Health.',
    );

    const dbStart = Date.now();
    let dbHealthy = false;
    let dbLatencyMs = 0;
    try {
      await pool.query('SELECT 1');
      dbHealthy = true;
      dbLatencyMs = Date.now() - dbStart;
    } catch {
      dbHealthy = false;
    }

    const [deploymentsRes, auditRes] = await Promise.all([
      pool.query(`SELECT * FROM system_deployments ORDER BY deployed_at DESC LIMIT 50`),
      pool.query(`SELECT * FROM release_audit_logs ORDER BY created_at DESC LIMIT 50`),
    ]);

    const latestByComponent = (comp: string) =>
      deploymentsRes.rows.find((d) => d.component === comp) || null;

    const backendLatest = latestByComponent('BACKEND_API');
    const portalLatest = latestByComponent('ADMIN_PORTAL');
    const dbLatest = latestByComponent('DATABASE_SCHEMA');

    return {
      environment: process.env.NODE_ENV || 'production',
      serverTimeUtc: new Date().toISOString(),
      uptimeSeconds: Math.floor(process.uptime()),
      versions: {
        backendApiVersion: backendLatest?.current_version || BACKEND_API_VERSION,
        backendPreviousVersion: backendLatest?.previous_version || '0.9.0',
        adminPortalVersion: portalLatest?.current_version || ADMIN_PORTAL_VERSION,
        adminPortalPreviousVersion: portalLatest?.previous_version || '0.9.0',
        databaseSchemaVersion: dbLatest?.schema_version || DB_SCHEMA_VERSION,
        latestDeploymentDate: backendLatest?.deployed_at || new Date().toISOString(),
        currentDeploymentStatus: backendLatest?.deployment_status || 'SUCCESS',
      },
      services: {
        backendService: 'HEALTHY',
        apiHealth: 'OPERATIONAL',
        databaseHealth: dbHealthy ? 'CONNECTED' : 'DEGRADED',
        databaseLatencyMs: dbLatencyMs,
        otpSmsService:
          process.env.TWILIO_ACCOUNT_SID || process.env.SMS_WEBHOOK_URL
            ? 'CONFIGURED_EXTERNAL_GATEWAY'
            : 'DEV_PREVIEW_MODE_CONFIGURE_ENV',
        pushNotificationService: process.env.FCM_SERVER_KEY
          ? 'FCM_ENABLED'
          : 'IN_APP_POLLING_CONFIGURE_FCM_ENV',
        backgroundSlaAndMovementJob: 'RUNNING_15S_INTERVAL',
      },
      deployments: deploymentsRes.rows,
      releaseAuditLogs: auditRes.rows,
    };
  }

  @Post('admin/deployments')
  async recordDeployment(
    @Headers('authorization') authHeader: string | undefined,
    @Body()
    body: {
      component: 'BACKEND_API' | 'ADMIN_PORTAL' | 'DATABASE_SCHEMA';
      currentVersion: string;
      schemaVersion?: string;
      environment?: 'development' | 'staging' | 'production';
      deploymentStatus?: 'SUCCESS' | 'FAILED' | 'ROLLED_BACK';
      notes?: string;
    },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);

    const component = body.component;
    if (!['BACKEND_API', 'ADMIN_PORTAL', 'DATABASE_SCHEMA'].includes(component)) {
      throw new HttpException('Invalid component.', HttpStatus.BAD_REQUEST);
    }
    const currentVersion = (body.currentVersion || '').trim();
    if (!currentVersion) {
      throw new HttpException('Current version is required.', HttpStatus.BAD_REQUEST);
    }

    const prevRes = await pool.query(
      `SELECT current_version FROM system_deployments WHERE component = $1 ORDER BY deployed_at DESC LIMIT 1`,
      [component],
    );
    const previousVersion = prevRes.rows[0]?.current_version || '1.0.0';

    const inserted = await pool.query(
      `INSERT INTO system_deployments
         (component, previous_version, current_version, schema_version, environment, deployment_status, notes, deployed_by_code)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8)
       RETURNING *`,
      [
        component,
        previousVersion,
        currentVersion,
        (body.schemaVersion || DB_SCHEMA_VERSION).trim(),
        body.environment || 'production',
        body.deploymentStatus || 'SUCCESS',
        (body.notes || '').trim(),
        claims.code,
      ],
    );

    const action =
      component === 'ADMIN_PORTAL'
        ? 'DEPLOY_PORTAL'
        : component === 'BACKEND_API'
          ? 'DEPLOY_BACKEND'
          : 'DEPLOY_SCHEMA';

    await this.recordAudit(
      claims.code,
      claims.role,
      action,
      component,
      currentVersion,
      `Deployed ${component} ${previousVersion} -> ${currentVersion} (${body.deploymentStatus || 'SUCCESS'}).`,
    );

    return inserted.rows[0];
  }

  @Post('admin/deployments/:id/rollback')
  async rollbackDeployment(
    @Headers('authorization') authHeader: string | undefined,
    @Param('id') id: string,
    @Body() body: { reason?: string },
  ) {
    const claims = verifyBearerToken(authHeader);
    requireSuperAdminClaim(claims);

    const targetRes = await pool.query(`SELECT * FROM system_deployments WHERE id = $1`, [id]);
    if (targetRes.rows.length === 0) {
      throw new HttpException('Deployment record not found.', HttpStatus.NOT_FOUND);
    }
    const target = targetRes.rows[0];

    const rolled = await pool.query(
      `INSERT INTO system_deployments
         (component, previous_version, current_version, schema_version, environment, deployment_status, notes, deployed_by_code)
       VALUES ($1, $2, $3, $4, $5, 'ROLLED_BACK', $6, $7)
       RETURNING *`,
      [
        target.component,
        target.current_version,
        target.previous_version,
        target.schema_version,
        target.environment,
        `Rolled back to previous stable ${target.previous_version}. ${(body.reason || '').trim()}`.trim(),
        claims.code,
      ],
    );

    await this.recordAudit(
      claims.code,
      claims.role,
      'ROLLBACK_RELEASE',
      target.component,
      target.previous_version,
      `Rolled back ${target.component} from ${target.current_version} to ${target.previous_version}.`,
    );

    return rolled.rows[0];
  }

  private async recordAudit(
    actorCode: string,
    actorRole: string,
    action: string,
    targetComponent: string,
    targetVersion: string,
    details: string,
  ) {
    await pool.query(
      `INSERT INTO release_audit_logs (actor_code, actor_role, action, target_component, target_version, details)
       VALUES ($1, $2, $3, $4, $5, $6)`,
      [actorCode, actorRole, action, targetComponent, targetVersion, details],
    );
  }
}
