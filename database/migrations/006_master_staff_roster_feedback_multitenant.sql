-- Migration 006: Multi-Tenant Master Staff Sheet (Excel Import/Export & History),
-- Supervisor Daily Shift Rosters, Assigned Supervisor Contact Sync,
-- and Staff/Supervisor/Admin Feedback & Change Requests for the Backend Team.
-- Strictly additive & idempotent — preserves all existing data and tables.

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- 1. Extend employees with multi-company tenant isolation, building, assigned supervisor, and shift roster metadata
ALTER TABLE employees
    ADD COLUMN IF NOT EXISTS company_code VARCHAR(64) NOT NULL DEFAULT 'KV_DEFAULT',
    ADD COLUMN IF NOT EXISTS company_site VARCHAR(160) NOT NULL DEFAULT 'KV Workplace Enterprise Pvt. Ltd.',
    ADD COLUMN IF NOT EXISTS building_name VARCHAR(80) NOT NULL DEFAULT 'Tower A (HQ)',
    ADD COLUMN IF NOT EXISTS assigned_supervisor_code VARCHAR(32) NOT NULL DEFAULT 'SUP-101',
    ADD COLUMN IF NOT EXISTS assigned_supervisor_name VARCHAR(120) NOT NULL DEFAULT 'Rajesh Verma',
    ADD COLUMN IF NOT EXISTS assigned_supervisor_phone VARCHAR(32) NOT NULL DEFAULT '+91 9876540101',
    ADD COLUMN IF NOT EXISTS authorized_locations TEXT NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS shift_name VARCHAR(80) NOT NULL DEFAULT 'Morning Shift',
    ADD COLUMN IF NOT EXISTS shift_start_time VARCHAR(16) NOT NULL DEFAULT '07:00',
    ADD COLUMN IF NOT EXISTS shift_end_time VARCHAR(16) NOT NULL DEFAULT '16:00';

CREATE INDEX IF NOT EXISTS idx_employees_company_active ON employees (company_code, is_active, role);
CREATE INDEX IF NOT EXISTS idx_employees_building_floor ON employees (company_code, building_name, assigned_floor_name, is_active);

-- 2. Master Staff Sheet Excel Import History & Error Reports
CREATE TABLE IF NOT EXISTS staff_import_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_code VARCHAR(64) NOT NULL DEFAULT 'KV_DEFAULT',
    file_name VARCHAR(255) NOT NULL,
    imported_by_id UUID REFERENCES employees(id) ON DELETE SET NULL,
    imported_by_code VARCHAR(32) NOT NULL,
    total_rows INTEGER NOT NULL DEFAULT 0,
    created_count INTEGER NOT NULL DEFAULT 0,
    updated_count INTEGER NOT NULL DEFAULT 0,
    deactivated_count INTEGER NOT NULL DEFAULT 0,
    skipped_count INTEGER NOT NULL DEFAULT 0,
    error_count INTEGER NOT NULL DEFAULT 0,
    error_report_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    imported_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_staff_import_history_company ON staff_import_history (company_code, imported_at DESC);

-- 3. Supervisor-Managed Daily Shift Rosters (monitored by Admin, synced across all portals)
CREATE TABLE IF NOT EXISTS daily_shift_rosters (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_code VARCHAR(64) NOT NULL DEFAULT 'KV_DEFAULT',
    roster_date DATE NOT NULL DEFAULT CURRENT_DATE,
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(32) NOT NULL,
    employee_name VARCHAR(120) NOT NULL,
    building_name VARCHAR(80) NOT NULL DEFAULT 'Tower A (HQ)',
    floor_name VARCHAR(80) NOT NULL,
    work_area VARCHAR(80) NOT NULL DEFAULT 'Pantry',
    shift_name VARCHAR(80) NOT NULL DEFAULT 'Morning Shift',
    start_time VARCHAR(16) NOT NULL DEFAULT '07:00',
    end_time VARCHAR(16) NOT NULL DEFAULT '16:00',
    notes TEXT NOT NULL DEFAULT '',
    updated_by_code VARCHAR(32) NOT NULL,
    updated_by_role VARCHAR(24) NOT NULL DEFAULT 'SUPERVISOR',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (company_code, roster_date, employee_id)
);
CREATE INDEX IF NOT EXISTS idx_daily_roster_lookup ON daily_shift_rosters (company_code, roster_date DESC, building_name, floor_name);

-- 4. Feedback & Change Requests (Staff, Supervisor, and Admin -> Backend Team)
CREATE TABLE IF NOT EXISTS feedback_requests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ticket_code VARCHAR(32) NOT NULL UNIQUE,
    company_code VARCHAR(64) NOT NULL DEFAULT 'KV_DEFAULT',
    submitted_by_id UUID REFERENCES employees(id) ON DELETE SET NULL,
    submitted_by_code VARCHAR(32) NOT NULL,
    submitted_by_name VARCHAR(120) NOT NULL,
    submitted_by_role VARCHAR(24) NOT NULL CHECK (submitted_by_role IN ('EMPLOYEE', 'SUPERVISOR', 'ADMIN')),
    category VARCHAR(64) NOT NULL DEFAULT 'Feature Request',
    priority VARCHAR(16) NOT NULL DEFAULT 'MEDIUM' CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT')),
    title VARCHAR(180) NOT NULL,
    description TEXT NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'IN_REVIEW', 'PLANNED', 'IN_PROGRESS', 'COMPLETED', 'DECLINED')),
    backend_team_response TEXT NOT NULL DEFAULT '',
    updated_by_code VARCHAR(32),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_feedback_company_status ON feedback_requests (company_code, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_feedback_submitter ON feedback_requests (submitted_by_id, created_at DESC);
