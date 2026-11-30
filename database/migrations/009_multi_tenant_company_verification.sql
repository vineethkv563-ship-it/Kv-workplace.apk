-- =============================================================================
-- Migration 009: Multi-Tenant Company Verification & Strict Tenant Isolation
-- =============================================================================
-- Adds canonical multi-company schema columns, required company_id foreign keys
-- across tenant-specific operational tables, device-company bindings, company
-- settings, and audit logging. Seeds 3 sample development companies without
-- hardcoding any single company in application logic.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- 1. Enhance canonical companies table (supports company_id / id compatibility)
CREATE TABLE IF NOT EXISTS companies (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_code VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(160) NOT NULL,
    address TEXT DEFAULT '',
    contact_phone VARCHAR(40) DEFAULT '',
    company_logo TEXT DEFAULT '',
    company_status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE' CHECK (company_status IN ('ACTIVE', 'INACTIVE')),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE companies ADD COLUMN IF NOT EXISTS company_logo TEXT DEFAULT '';
ALTER TABLE companies ADD COLUMN IF NOT EXISTS company_status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE';
UPDATE companies SET company_status = CASE WHEN is_active THEN 'ACTIVE' ELSE 'INACTIVE' END
 WHERE company_status IS NULL OR company_status = '';

CREATE UNIQUE INDEX IF NOT EXISTS idx_companies_code_upper ON companies (UPPER(company_code));

-- 2. Company settings (1-to-1 per company)
CREATE TABLE IF NOT EXISTS company_settings (
    company_id UUID PRIMARY KEY REFERENCES companies(id) ON DELETE CASCADE,
    geofence_required BOOLEAN NOT NULL DEFAULT TRUE,
    allow_company_switch_when_idle BOOLEAN NOT NULL DEFAULT TRUE,
    max_registered_devices INT NOT NULL DEFAULT 500,
    shift_lock_hours INT NOT NULL DEFAULT 9,
    settings_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    updated_by_code VARCHAR(64) DEFAULT 'SYSTEM',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 3. Tenant-isolated departments
CREATE TABLE IF NOT EXISTS departments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    name VARCHAR(120) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (company_id, name)
);

-- 4. Company administrators mapping (explicit tenant permission assignments)
CREATE TABLE IF NOT EXISTS company_administrators (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    employee_id UUID NOT NULL,
    is_super_admin BOOLEAN NOT NULL DEFAULT FALSE,
    permissions_json JSONB NOT NULL DEFAULT '["MANAGE_STAFF","VIEW_REPORTS","MANAGE_SHIFTS"]'::jsonb,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (company_id, employee_id)
);

-- 5. Company device associations
CREATE TABLE IF NOT EXISTS company_devices (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    device_fingerprint VARCHAR(160) NOT NULL,
    employee_id UUID,
    employee_code VARCHAR(64),
    device_model VARCHAR(120) DEFAULT '',
    manufacturer VARCHAR(120) DEFAULT '',
    android_version VARCHAR(40) DEFAULT '',
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED', 'REVOKED')),
    registered_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_verified_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (company_id, device_fingerprint)
);

-- 6. Tenant-isolated events & reports tables
CREATE TABLE IF NOT EXISTS attendance_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    employee_id UUID NOT NULL,
    session_id UUID,
    event_type VARCHAR(40) NOT NULL,
    event_payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS company_reports (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    report_type VARCHAR(64) NOT NULL,
    generated_by_code VARCHAR(64) NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    summary_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 7. Company verification & tenant security audit log
CREATE TABLE IF NOT EXISTS company_verification_audits (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID REFERENCES companies(id) ON DELETE SET NULL,
    attempted_code VARCHAR(64) NOT NULL,
    outcome VARCHAR(40) NOT NULL, -- VERIFIED, INVALID_CODE, INACTIVE, REVOKED, SWITCHED
    device_fingerprint VARCHAR(160) DEFAULT '',
    actor_code VARCHAR(64) DEFAULT 'PRE_AUTH',
    detail TEXT DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 8. Add required company_id foreign keys to existing tenant-scoped tables
ALTER TABLE employees ADD COLUMN IF NOT EXISTS company_id UUID REFERENCES companies(id) ON DELETE RESTRICT;
ALTER TABLE attendance_sessions ADD COLUMN IF NOT EXISTS company_id UUID REFERENCES companies(id) ON DELETE RESTRICT;
ALTER TABLE location_pings ADD COLUMN IF NOT EXISTS company_id UUID REFERENCES companies(id) ON DELETE RESTRICT;
ALTER TABLE call_duration_logs ADD COLUMN IF NOT EXISTS company_id UUID REFERENCES companies(id) ON DELETE RESTRICT;
ALTER TABLE managed_devices ADD COLUMN IF NOT EXISTS company_id UUID REFERENCES companies(id) ON DELETE RESTRICT;
ALTER TABLE shift_configs ADD COLUMN IF NOT EXISTS company_id UUID REFERENCES companies(id) ON DELETE CASCADE;
ALTER TABLE weekly_rosters ADD COLUMN IF NOT EXISTS company_id UUID REFERENCES companies(id) ON DELETE CASCADE;
ALTER TABLE weekly_roster_entries ADD COLUMN IF NOT EXISTS company_id UUID REFERENCES companies(id) ON DELETE CASCADE;

CREATE INDEX IF NOT EXISTS idx_employees_company_id ON employees (company_id);
CREATE INDEX IF NOT EXISTS idx_attendance_sessions_company_id ON attendance_sessions (company_id, date_key);
CREATE INDEX IF NOT EXISTS idx_location_pings_company_id ON location_pings (company_id, recorded_at);
CREATE INDEX IF NOT EXISTS idx_call_duration_logs_company_id ON call_duration_logs (company_id, started_at);
CREATE INDEX IF NOT EXISTS idx_managed_devices_company_id ON managed_devices (company_id);
CREATE INDEX IF NOT EXISTS idx_company_devices_company_id ON company_devices (company_id, status);
CREATE INDEX IF NOT EXISTS idx_company_reports_company_id ON company_reports (company_id, created_at DESC);

-- 9. Seed sample development companies (multi-tenant reusable architecture)
INSERT INTO companies (company_code, name, address, contact_phone, company_status, is_active)
VALUES
    ('CARELONDTSS', 'Carelon', 'Carelon Operations Campus', '+91 40-4000-1100', 'ACTIVE', TRUE),
    ('ABCFACILITY', 'ABC Facility Services', 'ABC Corporate Park', '+91 22-4000-2200', 'ACTIVE', TRUE),
    ('XYZWORKSPACE', 'XYZ Workspace', 'XYZ Tech Hub', '+91 80-4000-3300', 'ACTIVE', TRUE)
ON CONFLICT (company_code) DO NOTHING;

-- Ensure company_settings exists for every registered company
INSERT INTO company_settings (company_id)
SELECT id FROM companies
ON CONFLICT (company_id) DO NOTHING;

-- Backfill existing employees lacking a company_id to their matching company or default active company
UPDATE employees e
   SET company_id = COALESCE(
       (SELECT c.id FROM companies c WHERE LOWER(c.name) = LOWER(e.company_name) LIMIT 1),
       (SELECT c.id FROM companies c WHERE c.company_code = 'CARELONDTSS' LIMIT 1),
       (SELECT c.id FROM companies c ORDER BY c.created_at ASC LIMIT 1)
   )
 WHERE e.company_id IS NULL;

UPDATE attendance_sessions a
   SET company_id = e.company_id
  FROM employees e
 WHERE a.employee_id = e.id AND a.company_id IS NULL;

UPDATE location_pings l
   SET company_id = e.company_id
  FROM employees e
 WHERE l.employee_id = e.id AND l.company_id IS NULL;

UPDATE call_duration_logs c
   SET company_id = e.company_id
  FROM employees e
 WHERE c.employee_id = e.id AND c.company_id IS NULL;
