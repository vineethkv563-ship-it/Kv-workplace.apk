-- Migration 012: Centralized Three-Level RBAC, Site-Scoped Admin Assignment & Company-Isolated Festival Themes
-- Strictly non-destructive additive migration preserving all existing companies, users, credentials, and operational records.

-- 1. Optional Site / Building Assignment on Employee / Admin Accounts (Section 3 & Section 9)
ALTER TABLE employees
  ADD COLUMN IF NOT EXISTS assigned_site_name VARCHAR(160) NOT NULL DEFAULT '';

-- 2. Company-Isolated Festival Theme & Workplace Mode Table (Section 7)
-- Updating Carelon's Festival Theme synchronizes automatically to Carelon Admin, Supervisors & Staff
-- and NEVER leaks to Company B or any other company.
CREATE TABLE IF NOT EXISTS company_workplace_themes (
  company_id VARCHAR(64) PRIMARY KEY,
  company_name VARCHAR(160) NOT NULL DEFAULT '',
  active_mode VARCHAR(24) NOT NULL DEFAULT 'DUTY'
    CHECK (active_mode IN ('DUTY', 'FESTIVAL')),
  festival_event_title VARCHAR(160) NOT NULL DEFAULT '',
  festival_theme_key VARCHAR(64) NOT NULL DEFAULT 'DEFAULT',
  supervisor_duty_photo_access BOOLEAN NOT NULL DEFAULT FALSE,
  updated_by_code VARCHAR(64) NOT NULL DEFAULT 'SYSTEM',
  updated_by_name VARCHAR(140) NOT NULL DEFAULT 'KV Workplace System',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Seed isolated default workplace themes for registered companies (idempotent)
INSERT INTO company_workplace_themes
  (company_id, company_name, active_mode, festival_event_title, festival_theme_key, supervisor_duty_photo_access, updated_by_code, updated_by_name)
SELECT c.id, c.name, 'DUTY', '', 'DEFAULT', FALSE, 'SYSTEM', 'KV Workplace System'
FROM companies c
ON CONFLICT (company_id) DO NOTHING;

-- 3. Admin Login & Governance Activity History Table (Section 9)
CREATE TABLE IF NOT EXISTS admin_activity_logs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  admin_id VARCHAR(64) NOT NULL,
  admin_code VARCHAR(64) NOT NULL,
  company_id VARCHAR(64) NOT NULL DEFAULT '',
  assigned_site_name VARCHAR(160) NOT NULL DEFAULT '',
  event_type VARCHAR(64) NOT NULL,
  detail TEXT NOT NULL DEFAULT '',
  actor_code VARCHAR(64) NOT NULL DEFAULT 'SYSTEM',
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_admin_activity_logs_admin
  ON admin_activity_logs(admin_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_admin_activity_logs_company
  ON admin_activity_logs(company_id, created_at DESC);
