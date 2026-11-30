-- KV WORKPLACE MIGRATION 005
-- Duty Mode & Festival Mode, Isolated Duty Photos, Daily Shift Roster, and Master Staff Sheet Excel History
-- Non-destructive extension preserving all existing tables and data.

ALTER TABLE IF EXISTS employees
    ADD COLUMN IF NOT EXISTS building TEXT NOT NULL DEFAULT 'Tower A (HQ)',
    ADD COLUMN IF NOT EXISTS assigned_floor TEXT NOT NULL DEFAULT '1st Floor',
    ADD COLUMN IF NOT EXISTS assigned_work_area TEXT NOT NULL DEFAULT 'Main Wing',
    ADD COLUMN IF NOT EXISTS assigned_supervisor_phone TEXT NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS authorized_buildings TEXT NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS can_access_duty_photos BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE IF NOT EXISTS workplace_mode_config (
    id TEXT PRIMARY KEY DEFAULT 'default',
    active_mode TEXT NOT NULL DEFAULT 'DUTY' CHECK (active_mode IN ('DUTY', 'FESTIVAL')),
    supervisor_duty_photo_access BOOLEAN NOT NULL DEFAULT FALSE,
    festival_event_title TEXT NOT NULL DEFAULT '',
    updated_by_code TEXT NOT NULL DEFAULT 'admin',
    updated_by_name TEXT NOT NULL DEFAULT 'KV Workplace Administrator',
    updated_at BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS duty_photos (
    id TEXT PRIMARY KEY,
    company_name TEXT NOT NULL,
    employee_id TEXT NOT NULL,
    employee_code TEXT NOT NULL,
    employee_name TEXT NOT NULL,
    date_key TEXT NOT NULL,
    site_name TEXT NOT NULL,
    building TEXT NOT NULL,
    floor_name TEXT NOT NULL,
    work_area TEXT NOT NULL,
    activity_category TEXT NOT NULL,
    notes TEXT NOT NULL DEFAULT '',
    file_path TEXT NOT NULL,
    captured_at BIGINT NOT NULL,
    sync_status TEXT NOT NULL DEFAULT 'PENDING'
);

CREATE INDEX IF NOT EXISTS idx_duty_photos_company_date ON duty_photos (company_name, date_key);
CREATE INDEX IF NOT EXISTS idx_duty_photos_employee_time ON duty_photos (employee_id, captured_at);
CREATE INDEX IF NOT EXISTS idx_duty_photos_site_floor ON duty_photos (site_name, floor_name);

CREATE TABLE IF NOT EXISTS daily_shift_rosters (
    id TEXT PRIMARY KEY,
    company_name TEXT NOT NULL,
    date_key TEXT NOT NULL,
    employee_id TEXT NOT NULL,
    employee_code TEXT NOT NULL,
    employee_name TEXT NOT NULL,
    designation TEXT NOT NULL,
    mobile_number TEXT NOT NULL,
    building TEXT NOT NULL,
    floor_name TEXT NOT NULL,
    work_area TEXT NOT NULL,
    shift_name TEXT NOT NULL,
    start_hour INT NOT NULL,
    start_minute INT NOT NULL,
    end_hour INT NOT NULL,
    end_minute INT NOT NULL,
    supervisor_id TEXT NOT NULL,
    supervisor_code TEXT NOT NULL,
    supervisor_name TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'SCHEDULED',
    updated_at BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_daily_shift_rosters_company_date ON daily_shift_rosters (company_name, date_key);
CREATE INDEX IF NOT EXISTS idx_daily_shift_rosters_emp_date ON daily_shift_rosters (employee_id, date_key);
CREATE INDEX IF NOT EXISTS idx_daily_shift_rosters_bldg_floor ON daily_shift_rosters (building, floor_name);

CREATE TABLE IF NOT EXISTS master_import_history (
    id TEXT PRIMARY KEY,
    company_name TEXT NOT NULL,
    file_name TEXT NOT NULL,
    imported_by_code TEXT NOT NULL,
    total_rows INT NOT NULL,
    created_count INT NOT NULL,
    updated_count INT NOT NULL,
    deactivated_count INT NOT NULL,
    error_count INT NOT NULL,
    error_report_text TEXT NOT NULL DEFAULT '',
    imported_at BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_master_import_history_time ON master_import_history (imported_at DESC);
