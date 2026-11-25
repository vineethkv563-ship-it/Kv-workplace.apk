-- KV Workplace (Office OS) — Housekeeping Operations, Floor Assignment & QR Tracking Schema

ALTER TABLE employees DROP CONSTRAINT IF EXISTS employees_role_check;
ALTER TABLE employees ADD CONSTRAINT employees_role_check
    CHECK (role IN ('EMPLOYEE', 'SUPERVISOR', 'ADMIN'));

CREATE TABLE IF NOT EXISTS housekeeping_zones (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    qr_code VARCHAR(32) NOT NULL UNIQUE,
    building VARCHAR(80) NOT NULL,
    floor_name VARCHAR(40) NOT NULL,
    wing VARCHAR(40) NOT NULL,
    area_type VARCHAR(32) NOT NULL CHECK (area_type IN ('RESTROOM', 'PANTRY', 'WORKSTATION', 'COMMON_AREA')),
    area_name VARCHAR(120) NOT NULL,
    verification_secret VARCHAR(32) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS floor_assignments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    zone_id UUID NOT NULL REFERENCES housekeeping_zones(id) ON DELETE CASCADE,
    qr_code VARCHAR(32) NOT NULL,
    building VARCHAR(80) NOT NULL,
    floor_name VARCHAR(40) NOT NULL,
    wing VARCHAR(40) NOT NULL,
    area_name VARCHAR(120) NOT NULL,
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(32) NOT NULL,
    employee_name VARCHAR(120) NOT NULL,
    schedule_type VARCHAR(16) NOT NULL DEFAULT 'DAILY' CHECK (schedule_type IN ('DAILY', 'WEEKLY', 'SHIFT')),
    shift_name VARCHAR(80) NOT NULL DEFAULT 'Day Shift 09:00–18:00',
    assignment_status VARCHAR(20) NOT NULL DEFAULT 'ASSIGNED' CHECK (assignment_status IN ('ASSIGNED', 'REASSIGNED', 'UNASSIGNED')),
    assigned_by_code VARCHAR(32) NOT NULL,
    assigned_by_role VARCHAR(20) NOT NULL,
    previous_employee_code VARCHAR(32),
    previous_employee_name VARCHAR(120),
    reassignment_note TEXT DEFAULT '',
    effective_date_key VARCHAR(10) NOT NULL,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE INDEX IF NOT EXISTS idx_floor_assignments_zone_active ON floor_assignments (zone_id, is_active);
CREATE INDEX IF NOT EXISTS idx_floor_assignments_emp_active ON floor_assignments (employee_id, is_active);

CREATE TABLE IF NOT EXISTS qr_scan_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(32) NOT NULL,
    employee_name VARCHAR(120) NOT NULL,
    zone_id UUID NOT NULL REFERENCES housekeeping_zones(id) ON DELETE CASCADE,
    qr_code VARCHAR(32) NOT NULL,
    building VARCHAR(80) NOT NULL,
    floor_name VARCHAR(40) NOT NULL,
    wing VARCHAR(40) NOT NULL,
    area_name VARCHAR(120) NOT NULL,
    scan_type VARCHAR(24) NOT NULL CHECK (scan_type IN ('CHECK_IN', 'CHECK_OUT', 'SUPERVISOR_VERIFY')),
    is_authorized BOOLEAN NOT NULL DEFAULT TRUE,
    warning_message TEXT DEFAULT '',
    date_key VARCHAR(10) NOT NULL,
    scanned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    check_out_at TIMESTAMPTZ,
    optional_lat DOUBLE PRECISION,
    optional_lng DOUBLE PRECISION,
    verified_by_supervisor_code VARCHAR(32)
);

CREATE INDEX IF NOT EXISTS idx_qr_scans_emp_time ON qr_scan_logs (employee_id, scanned_at DESC);
CREATE INDEX IF NOT EXISTS idx_qr_scans_date_zone ON qr_scan_logs (date_key, zone_id);

CREATE TABLE IF NOT EXISTS cleaning_complaints (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ticket_code VARCHAR(32) NOT NULL UNIQUE,
    zone_id UUID NOT NULL REFERENCES housekeeping_zones(id) ON DELETE CASCADE,
    qr_code VARCHAR(32) NOT NULL,
    building VARCHAR(80) NOT NULL,
    floor_name VARCHAR(40) NOT NULL,
    wing VARCHAR(40) NOT NULL,
    area_name VARCHAR(120) NOT NULL,
    category VARCHAR(80) NOT NULL,
    description TEXT NOT NULL,
    priority VARCHAR(16) NOT NULL CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    before_photo_url TEXT,
    after_photo_url TEXT,
    reported_by_id UUID NOT NULL REFERENCES employees(id),
    reported_by_code VARCHAR(32) NOT NULL,
    reported_by_name VARCHAR(120) NOT NULL,
    assigned_employee_id UUID REFERENCES employees(id),
    assigned_employee_code VARCHAR(32),
    assigned_employee_name VARCHAR(120),
    status VARCHAR(28) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACCEPTED', 'IN_PROGRESS', 'COMPLETED', 'VERIFICATION_PENDING', 'VERIFIED', 'REJECTED')),
    reported_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    due_at TIMESTAMPTZ NOT NULL,
    accepted_at TIMESTAMPTZ,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    verified_at TIMESTAMPTZ,
    verified_by_name VARCHAR(120),
    rejection_remarks TEXT DEFAULT '',
    reassignment_requested BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_complaints_status_time ON cleaning_complaints (status, reported_at DESC);
CREATE INDEX IF NOT EXISTS idx_complaints_assigned_status ON cleaning_complaints (assigned_employee_id, status);
