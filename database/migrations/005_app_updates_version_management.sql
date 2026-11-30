-- =============================================================================
-- Migration 005: App In-App Updates, Version Management & System Deployments
-- Strictly additive & idempotent (preserves all existing staff, shifts,
-- floor assignments, complaints, movement alerts, and audit history).
-- =============================================================================

CREATE TABLE IF NOT EXISTS app_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    version_name VARCHAR(32) NOT NULL UNIQUE,
    version_code INTEGER NOT NULL DEFAULT 1,
    release_date DATE NOT NULL DEFAULT CURRENT_DATE,
    release_title VARCHAR(180) NOT NULL,
    new_features JSONB NOT NULL DEFAULT '[]'::jsonb,
    bug_fixes JSONB NOT NULL DEFAULT '[]'::jsonb,
    performance_improvements JSONB NOT NULL DEFAULT '[]'::jsonb,
    security_updates JSONB NOT NULL DEFAULT '[]'::jsonb,
    update_instructions TEXT NOT NULL DEFAULT 'Update via Google Play Store or your organization managed app store.',
    update_type VARCHAR(24) NOT NULL DEFAULT 'OPTIONAL' CHECK (update_type IN ('OPTIONAL', 'MANDATORY')),
    min_supported_version VARCHAR(32) NOT NULL DEFAULT '1.0.0',
    distribution_channel VARCHAR(32) NOT NULL DEFAULT 'GOOGLE_PLAY',
    update_url TEXT NOT NULL DEFAULT 'https://play.google.com/store/apps/details?id=com.aistudio.kvworkplace.mrxqzt',
    publication_status VARCHAR(24) NOT NULL DEFAULT 'DRAFT' CHECK (publication_status IN ('DRAFT', 'PUBLISHED', 'WITHDRAWN')),
    published_by_code VARCHAR(64),
    published_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_app_versions_status_created
    ON app_versions (publication_status, created_at DESC);

CREATE TABLE IF NOT EXISTS device_version_reports (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id UUID,
    employee_code VARCHAR(64) NOT NULL,
    device_model VARCHAR(120) NOT NULL DEFAULT 'Android Device',
    android_version VARCHAR(32) NOT NULL DEFAULT 'Android',
    installed_version VARCHAR(32) NOT NULL,
    last_checked_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (employee_code, device_model)
);

CREATE TABLE IF NOT EXISTS system_deployments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    component VARCHAR(32) NOT NULL CHECK (component IN ('BACKEND_API', 'ADMIN_PORTAL', 'DATABASE_SCHEMA')),
    previous_version VARCHAR(32) NOT NULL DEFAULT '0.0.0',
    current_version VARCHAR(32) NOT NULL,
    schema_version VARCHAR(32) NOT NULL DEFAULT '005',
    environment VARCHAR(32) NOT NULL DEFAULT 'production' CHECK (environment IN ('development', 'staging', 'production')),
    deployment_status VARCHAR(24) NOT NULL DEFAULT 'SUCCESS' CHECK (deployment_status IN ('SUCCESS', 'FAILED', 'ROLLED_BACK')),
    notes TEXT NOT NULL DEFAULT '',
    deployed_by_code VARCHAR(64) NOT NULL DEFAULT 'SYSTEM',
    deployed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_system_deployments_component_date
    ON system_deployments (component, deployed_at DESC);

CREATE TABLE IF NOT EXISTS release_audit_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_code VARCHAR(64) NOT NULL,
    actor_role VARCHAR(32) NOT NULL,
    action VARCHAR(64) NOT NULL,
    target_component VARCHAR(64) NOT NULL,
    target_version VARCHAR(64) NOT NULL DEFAULT '',
    details TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_release_audit_created
    ON release_audit_logs (created_at DESC);

-- Seed initial baseline deployment versions once (never overwrites existing deployment rows)
INSERT INTO system_deployments (component, previous_version, current_version, schema_version, environment, deployment_status, notes, deployed_by_code)
SELECT 'BACKEND_API', '0.9.0', '1.0.0', '005', COALESCE(NULLIF(current_setting('app.environment', true), ''), 'production'), 'SUCCESS',
       'Initial production release with Staff OTP, 9-Hr Shift Attendance, Floor Complaints, Movement Monitoring & Version Management.', 'SYSTEM'
WHERE NOT EXISTS (SELECT 1 FROM system_deployments WHERE component = 'BACKEND_API');

INSERT INTO system_deployments (component, previous_version, current_version, schema_version, environment, deployment_status, notes, deployed_by_code)
SELECT 'ADMIN_PORTAL', '0.9.0', '1.0.0', '005', COALESCE(NULLIF(current_setting('app.environment', true), ''), 'production'), 'SUCCESS',
       'Initial Admin Web Portal with Version Management and Protected System Information.', 'SYSTEM'
WHERE NOT EXISTS (SELECT 1 FROM system_deployments WHERE component = 'ADMIN_PORTAL');

INSERT INTO system_deployments (component, previous_version, current_version, schema_version, environment, deployment_status, notes, deployed_by_code)
SELECT 'DATABASE_SCHEMA', '004', '005', '005', COALESCE(NULLIF(current_setting('app.environment', true), ''), 'production'), 'SUCCESS',
       'Applied additive migration 005_app_updates_version_management.sql with zero data loss.', 'SYSTEM'
WHERE NOT EXISTS (SELECT 1 FROM system_deployments WHERE component = 'DATABASE_SCHEMA');
