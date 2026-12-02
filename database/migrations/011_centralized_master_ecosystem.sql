-- Migration 011: Centralized Multi-Company Master Ecosystem
-- Non-destructive additive schema supporting:
-- 1. Strict multi-company isolation across floors, workstation zones, pantry wings, restroom wings
-- 2. Carelon initial structured areas (Zone A-D, North/South Pantry, East/West Restrooms: Male/Female/Inclusive)
-- 3. Multi-Shift-Mobile Management with priority_order (Priority 1 always first for all staff)
-- 4. Per-company Campus Geofence boundary enforcement (fail-closed Shift Login)
-- 5. Supervisor Shift Reporting System (On Duty / Upcoming Confirmed / Not Reported / Completed / Absent / Approved Leave)
-- 6. Field-Level Activity Audit History

-- 1. Structured Company Floors, Zones & Wings
CREATE TABLE IF NOT EXISTS company_floor_structures (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  company_id VARCHAR(64) NOT NULL,
  floor_name VARCHAR(120) NOT NULL,
  area_name VARCHAR(160) NOT NULL,
  area_type VARCHAR(40) NOT NULL DEFAULT 'WORKSTATION_ZONE'
    CHECK (area_type IN ('WORKSTATION_ZONE', 'PANTRY_WING', 'RESTROOM_WING', 'OTHER_OPERATIONAL_AREA')),
  gender_scope VARCHAR(24) NOT NULL DEFAULT 'GENERAL'
    CHECK (gender_scope IN ('GENERAL', 'MALE', 'FEMALE', 'INCLUSIVE')),
  sort_order INT NOT NULL DEFAULT 0,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_by VARCHAR(64) NOT NULL DEFAULT 'SYSTEM',
  updated_by VARCHAR(64) NOT NULL DEFAULT 'SYSTEM',
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  UNIQUE (company_id, floor_name, area_name)
);

CREATE INDEX IF NOT EXISTS idx_company_floor_structures_company
  ON company_floor_structures(company_id, is_active, floor_name);

-- 2. Multi-Shift-Mobile Management (Unlimited active numbers per company in explicit priority_order)
CREATE TABLE IF NOT EXISTS company_shift_mobiles (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  company_id VARCHAR(64) NOT NULL,
  label VARCHAR(120) NOT NULL,
  phone_number VARCHAR(32) NOT NULL,
  shift_name VARCHAR(64) NOT NULL DEFAULT '1st Shift',
  shift_window VARCHAR(64) NOT NULL DEFAULT '06:00 – 14:00',
  priority_order INT NOT NULL DEFAULT 1,
  operational_purpose VARCHAR(180) NOT NULL DEFAULT 'Primary Shift Operations Desk',
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_by VARCHAR(64) NOT NULL DEFAULT 'SYSTEM',
  updated_by VARCHAR(64) NOT NULL DEFAULT 'SYSTEM',
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_company_shift_mobiles_lookup
  ON company_shift_mobiles(company_id, is_active, priority_order);

-- 3. Per-Company Campus Geofence Configuration (Part 4: Fail-Closed Shift Login)
CREATE TABLE IF NOT EXISTS company_campus_geofences (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  company_id VARCHAR(64) NOT NULL UNIQUE,
  site_name VARCHAR(160) NOT NULL,
  address TEXT NOT NULL DEFAULT 'Authorized Campus Perimeter',
  latitude DOUBLE PRECISION NOT NULL,
  longitude DOUBLE PRECISION NOT NULL,
  radius_meters DOUBLE PRECISION NOT NULL DEFAULT 250.0,
  max_accuracy_meters DOUBLE PRECISION NOT NULL DEFAULT 85.0,
  block_mock_locations BOOLEAN NOT NULL DEFAULT TRUE,
  enforce_on_shift_login BOOLEAN NOT NULL DEFAULT TRUE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  updated_by VARCHAR(64) NOT NULL DEFAULT 'SYSTEM',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 4. Supervisor Shift Reporting System (Part 6 & Part 9)
CREATE TABLE IF NOT EXISTS supervisor_shift_reports (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  company_id VARCHAR(64) NOT NULL,
  supervisor_id VARCHAR(64) NOT NULL,
  supervisor_code VARCHAR(64) NOT NULL,
  supervisor_name VARCHAR(140) NOT NULL,
  supervisor_gender VARCHAR(16) NOT NULL DEFAULT 'MALE',
  phone_number VARCHAR(32) NOT NULL DEFAULT '',
  shift_date VARCHAR(16) NOT NULL,
  shift_name VARCHAR(64) NOT NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'NOT_REPORTED'
    CHECK (status IN ('NOT_REPORTED', 'ON_DUTY', 'SHIFT_COMPLETED', 'ABSENT', 'APPROVED_LEAVE')),
  confirmed_schedule BOOLEAN NOT NULL DEFAULT FALSE,
  reported_at TIMESTAMPTZ NULL,
  completed_at TIMESTAMPTZ NULL,
  remarks TEXT NOT NULL DEFAULT '',
  corrected_by_code VARCHAR(64) NULL,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_supervisor_shift_reports_board
  ON supervisor_shift_reports(company_id, shift_date, status);

-- Prevent duplicate active ON_DUTY shift reports for the same supervisor on the same date
CREATE UNIQUE INDEX IF NOT EXISTS uq_supervisor_active_duty_per_day
  ON supervisor_shift_reports(company_id, supervisor_id, shift_date)
  WHERE status = 'ON_DUTY';

-- 5. Field-Level Activity Audit History (Part 10 & Part 11)
CREATE TABLE IF NOT EXISTS field_activity_audits (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  company_id VARCHAR(64) NOT NULL,
  entity_type VARCHAR(64) NOT NULL,
  entity_id VARCHAR(96) NOT NULL,
  action VARCHAR(64) NOT NULL,
  field_name VARCHAR(96) NOT NULL,
  old_value TEXT NOT NULL DEFAULT '',
  new_value TEXT NOT NULL DEFAULT '',
  actor_code VARCHAR(64) NOT NULL,
  actor_role VARCHAR(32) NOT NULL,
  source_channel VARCHAR(32) NOT NULL DEFAULT 'WEB_ADMIN',
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_field_activity_audits_company
  ON field_activity_audits(company_id, created_at DESC);

-- 6. Seed Carelon (comp-carelon) Initial Floor, Workstation Zone, Pantry Wing & Restroom Wing Structure
INSERT INTO company_floor_structures
  (company_id, floor_name, area_name, area_type, gender_scope, sort_order, is_active, created_by, updated_by)
VALUES
  ('comp-carelon', '1st Floor', 'Zone A', 'WORKSTATION_ZONE', 'GENERAL', 1, TRUE, 'SYSTEM', 'SYSTEM'),
  ('comp-carelon', '1st Floor', 'Zone B', 'WORKSTATION_ZONE', 'GENERAL', 2, TRUE, 'SYSTEM', 'SYSTEM'),
  ('comp-carelon', '1st Floor', 'Zone C', 'WORKSTATION_ZONE', 'GENERAL', 3, TRUE, 'SYSTEM', 'SYSTEM'),
  ('comp-carelon', '1st Floor', 'Zone D', 'WORKSTATION_ZONE', 'GENERAL', 4, TRUE, 'SYSTEM', 'SYSTEM'),
  ('comp-carelon', '1st Floor', 'North Wing Pantry', 'PANTRY_WING', 'GENERAL', 5, TRUE, 'SYSTEM', 'SYSTEM'),
  ('comp-carelon', '1st Floor', 'South Wing Pantry', 'PANTRY_WING', 'GENERAL', 6, TRUE, 'SYSTEM', 'SYSTEM'),
  ('comp-carelon', '1st Floor', 'East Wing Restroom (Male)', 'RESTROOM_WING', 'MALE', 7, TRUE, 'SYSTEM', 'SYSTEM'),
  ('comp-carelon', '1st Floor', 'East Wing Restroom (Female)', 'RESTROOM_WING', 'FEMALE', 8, TRUE, 'SYSTEM', 'SYSTEM'),
  ('comp-carelon', '1st Floor', 'East Wing Restroom (Inclusive)', 'RESTROOM_WING', 'INCLUSIVE', 9, TRUE, 'SYSTEM', 'SYSTEM'),
  ('comp-carelon', '1st Floor', 'West Wing Restroom (Male)', 'RESTROOM_WING', 'MALE', 10, TRUE, 'SYSTEM', 'SYSTEM'),
  ('comp-carelon', '1st Floor', 'West Wing Restroom (Female)', 'RESTROOM_WING', 'FEMALE', 11, TRUE, 'SYSTEM', 'SYSTEM'),
  ('comp-carelon', '1st Floor', 'West Wing Restroom (Inclusive)', 'RESTROOM_WING', 'INCLUSIVE', 12, TRUE, 'SYSTEM', 'SYSTEM')
ON CONFLICT (company_id, floor_name, area_name) DO NOTHING;

-- Seed default Carelon Campus Geofence if not configured yet
INSERT INTO company_campus_geofences
  (company_id, site_name, address, latitude, longitude, radius_meters, max_accuracy_meters, block_mock_locations, enforce_on_shift_login, is_active, updated_by)
VALUES
  ('comp-carelon', 'Carelon Authorized Campus', 'Carelon Global Solutions Campus', 17.4486, 78.3908, 300.0, 85.0, TRUE, TRUE, TRUE, 'SYSTEM')
ON CONFLICT (company_id) DO NOTHING;

-- Seed default Carelon Primary Shift Mobile Numbers (Priority 1 always first for all staff)
INSERT INTO company_shift_mobiles
  (company_id, label, phone_number, shift_name, shift_window, priority_order, operational_purpose, is_active, created_by, updated_by)
SELECT 'comp-carelon', 'Carelon Primary Shift Mobile', '+91 9000100101', '1st Shift', '06:00 – 14:00', 1, 'Primary Shift Operations Desk', TRUE, 'SYSTEM', 'SYSTEM'
WHERE NOT EXISTS (
  SELECT 1 FROM company_shift_mobiles WHERE company_id = 'comp-carelon' AND priority_order = 1
);

INSERT INTO company_shift_mobiles
  (company_id, label, phone_number, shift_name, shift_window, priority_order, operational_purpose, is_active, created_by, updated_by)
SELECT 'comp-carelon', 'Carelon Secondary Shift Mobile', '+91 9000100102', '1st Shift', '06:00 – 14:00', 2, 'Backup Floor Support Desk', TRUE, 'SYSTEM', 'SYSTEM'
WHERE NOT EXISTS (
  SELECT 1 FROM company_shift_mobiles WHERE company_id = 'comp-carelon' AND priority_order = 2
);
