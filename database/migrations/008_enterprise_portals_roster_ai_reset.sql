-- =============================================================================
-- Migration 008: Enterprise Portals (Admin AI Chatbot, Super Admin Data Reset,
-- First-Time Password Lifecycle, Dynamic Org Hierarchy & Shift Master Config,
-- Weekly Office Reporting Duty Roster & Excel Import/Export History)
-- =============================================================================

-- 1. Extend employees with first-time login, password lifecycle, lockout & super admin columns
ALTER TABLE employees
  ADD COLUMN IF NOT EXISTS must_change_password BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS initial_password_active BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS is_super_admin BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS failed_login_attempts INTEGER NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS locked_until TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS employee_category VARCHAR(80) NOT NULL DEFAULT 'Permanent',
  ADD COLUMN IF NOT EXISTS password_updated_at TIMESTAMPTZ;

UPDATE employees SET is_super_admin = TRUE WHERE LOWER(employee_code) = 'admin';

-- 2. Dynamic Company -> Building -> Floor Hierarchy
CREATE TABLE IF NOT EXISTS companies (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  company_code VARCHAR(40) UNIQUE NOT NULL,
  name VARCHAR(160) NOT NULL,
  address TEXT NOT NULL DEFAULT '',
  contact_phone VARCHAR(40) NOT NULL DEFAULT '',
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS buildings (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  company_id UUID NOT NULL REFERENCES companies(id) ON DELETE RESTRICT,
  company_name VARCHAR(160) NOT NULL,
  building_code VARCHAR(40) NOT NULL,
  name VARCHAR(120) NOT NULL,
  address TEXT NOT NULL DEFAULT '',
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  UNIQUE(company_id, name)
);

CREATE TABLE IF NOT EXISTS org_floors (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  company_id UUID NOT NULL REFERENCES companies(id) ON DELETE RESTRICT,
  company_name VARCHAR(160) NOT NULL,
  building_id UUID NOT NULL REFERENCES buildings(id) ON DELETE RESTRICT,
  building_name VARCHAR(120) NOT NULL,
  floor_code VARCHAR(40) NOT NULL,
  name VARCHAR(120) NOT NULL,
  sort_order INTEGER NOT NULL DEFAULT 0,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  UNIQUE(building_id, name)
);

CREATE TABLE IF NOT EXISTS master_options (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  option_type VARCHAR(40) NOT NULL,
  value VARCHAR(120) NOT NULL,
  description TEXT NOT NULL DEFAULT '',
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  sort_order INTEGER NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  UNIQUE(option_type, value)
);

CREATE TABLE IF NOT EXISTS shift_configs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code VARCHAR(24) UNIQUE NOT NULL,
  display_name VARCHAR(120) NOT NULL,
  start_time VARCHAR(20) NOT NULL DEFAULT '',
  end_time VARCHAR(20) NOT NULL DEFAULT '',
  is_off_or_leave BOOLEAN NOT NULL DEFAULT FALSE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  sort_order INTEGER NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 3. Password Reset Requests & Audit Trail
CREATE TABLE IF NOT EXISTS password_reset_requests (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
  employee_code VARCHAR(40) NOT NULL,
  employee_name VARCHAR(160) NOT NULL,
  role VARCHAR(30) NOT NULL,
  registered_phone VARCHAR(40) NOT NULL,
  reason TEXT NOT NULL DEFAULT '',
  status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
  requested_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  handled_by_admin_code VARCHAR(40),
  handled_at TIMESTAMPTZ,
  admin_notes TEXT NOT NULL DEFAULT ''
);

CREATE INDEX IF NOT EXISTS idx_password_reset_status ON password_reset_requests(status, requested_at DESC);

CREATE TABLE IF NOT EXISTS password_audit_logs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  employee_code VARCHAR(40) NOT NULL,
  actor_code VARCHAR(40) NOT NULL,
  action VARCHAR(60) NOT NULL,
  detail TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 4. Weekly Office Reporting Duty Roster (Distinct from floor housekeeping allocation)
CREATE TABLE IF NOT EXISTS weekly_rosters (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  week_start_date DATE NOT NULL,
  week_end_date DATE NOT NULL,
  title VARCHAR(180) NOT NULL,
  company_name VARCHAR(160) NOT NULL DEFAULT '',
  building_name VARCHAR(120) NOT NULL DEFAULT '',
  floor_name VARCHAR(120) NOT NULL DEFAULT '',
  status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
  created_by_code VARCHAR(40) NOT NULL,
  created_by_name VARCHAR(160) NOT NULL,
  updated_by_code VARCHAR(40) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS weekly_roster_entries (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  roster_id UUID NOT NULL REFERENCES weekly_rosters(id) ON DELETE CASCADE,
  week_start_date DATE NOT NULL,
  employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
  employee_code VARCHAR(40) NOT NULL,
  employee_name VARCHAR(160) NOT NULL,
  designation VARCHAR(120) NOT NULL DEFAULT '',
  company_name VARCHAR(160) NOT NULL DEFAULT '',
  building_name VARCHAR(120) NOT NULL DEFAULT '',
  floor_name VARCHAR(120) NOT NULL DEFAULT '',
  mon_shift VARCHAR(24) NOT NULL DEFAULT '',
  tue_shift VARCHAR(24) NOT NULL DEFAULT '',
  wed_shift VARCHAR(24) NOT NULL DEFAULT '',
  thu_shift VARCHAR(24) NOT NULL DEFAULT '',
  fri_shift VARCHAR(24) NOT NULL DEFAULT '',
  sat_shift VARCHAR(24) NOT NULL DEFAULT '',
  sun_shift VARCHAR(24) NOT NULL DEFAULT '',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  UNIQUE(roster_id, employee_code)
);

CREATE TABLE IF NOT EXISTS roster_import_history (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  file_name VARCHAR(255) NOT NULL,
  week_start_date DATE NOT NULL,
  uploaded_by_code VARCHAR(40) NOT NULL,
  uploaded_by_name VARCHAR(160) NOT NULL,
  total_rows INTEGER NOT NULL DEFAULT 0,
  valid_rows INTEGER NOT NULL DEFAULT 0,
  invalid_rows INTEGER NOT NULL DEFAULT 0,
  overwritten_existing BOOLEAN NOT NULL DEFAULT FALSE,
  summary TEXT NOT NULL DEFAULT '',
  imported_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 5. Employee Transfer / Assignment History
CREATE TABLE IF NOT EXISTS employee_transfer_history (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
  employee_code VARCHAR(40) NOT NULL,
  employee_name VARCHAR(160) NOT NULL,
  previous_company VARCHAR(160) NOT NULL DEFAULT '',
  new_company VARCHAR(160) NOT NULL DEFAULT '',
  previous_building VARCHAR(120) NOT NULL DEFAULT '',
  new_building VARCHAR(120) NOT NULL DEFAULT '',
  previous_floor VARCHAR(120) NOT NULL DEFAULT '',
  new_floor VARCHAR(120) NOT NULL DEFAULT '',
  previous_supervisor VARCHAR(160) NOT NULL DEFAULT '',
  new_supervisor VARCHAR(160) NOT NULL DEFAULT '',
  changed_by_code VARCHAR(40) NOT NULL,
  reason TEXT NOT NULL DEFAULT '',
  changed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 6. Admin AI Chatbot Activity & Super Admin Data Reset Audit History
CREATE TABLE IF NOT EXISTS admin_chat_messages (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  session_id VARCHAR(80) NOT NULL,
  admin_code VARCHAR(40) NOT NULL,
  role VARCHAR(20) NOT NULL,
  message_text TEXT NOT NULL,
  query_category VARCHAR(40) NOT NULL DEFAULT 'GENERAL',
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS data_reset_history (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  admin_code VARCHAR(40) NOT NULL,
  admin_name VARCHAR(160) NOT NULL,
  reset_scope VARCHAR(32) NOT NULL,
  backup_file_path TEXT NOT NULL,
  deleted_summary JSONB NOT NULL DEFAULT '{}'::jsonb,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 7. Seed default Shift Configurations (dynamically editable by Admin)
INSERT INTO shift_configs (code, display_name, start_time, end_time, is_off_or_leave, sort_order)
VALUES
  ('A', 'Morning Shift A', '07:00', '16:00', FALSE, 1),
  ('B', 'Day Shift B', '09:00', '18:00', FALSE, 2),
  ('B2', 'Mid Shift B2', '13:00', '22:00', FALSE, 3),
  ('C', 'Night Shift C', '22:00', '07:00', FALSE, 4),
  ('WO', 'Weekly Off', '', '', TRUE, 5),
  ('Leave', 'Approved Leave', '', '', TRUE, 6),
  ('Holiday', 'Public Holiday', '', '', TRUE, 7)
ON CONFLICT (code) DO NOTHING;

-- 8. Seed initial Company -> Building -> Floors (dynamically editable by Admin)
INSERT INTO companies (company_code, name, address, contact_phone)
VALUES ('KV-ENT', 'KV Workplace Enterprise Pvt. Ltd.', 'Central Operations Campus', '+91 22-4000-1000')
ON CONFLICT (company_code) DO NOTHING;
