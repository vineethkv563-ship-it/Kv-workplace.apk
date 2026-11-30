-- Migration 004: Master Staff Management, Shift Attendance (9h Lock + Emergency Unlock),
-- Dynamic Floor->Area->Location Hierarchy, Floor-Wise Complaint SLA (5m/15m) & Atomic Claiming,
-- Push Notifications, and Staff Movement Monitoring (15m Inactivity Alerts).
-- Reuses and extends tables from migrations 001, 002, and 003 without breaking existing features.

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- 1. Roles
CREATE TABLE IF NOT EXISTS roles (
    code VARCHAR(32) PRIMARY KEY,
    display_name VARCHAR(64) NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO roles (code, display_name, description) VALUES
    ('ADMIN', 'Administrator', 'Full system access across all floors, staff, shifts, complaints, locations, emergency unlocks, and audit logs'),
    ('SUPERVISOR', 'Supervisor', 'Submit & track complaints, view Floor Staff Details (read-only), verify presence, and handle movement alerts'),
    ('EMPLOYEE', 'Staff', 'OTP login/logout, 9-hour shift attendance, floor-specific complaint handling with mandatory completion photo')
ON CONFLICT (code) DO NOTHING;

-- Extend employees table with registered mobile lookup, assigned floor/area, and last_login_at
ALTER TABLE employees
    ADD COLUMN IF NOT EXISTS assigned_floor_id UUID,
    ADD COLUMN IF NOT EXISTS assigned_floor_name VARCHAR(80) NOT NULL DEFAULT '7th Floor',
    ADD COLUMN IF NOT EXISTS assigned_area_name VARCHAR(80) NOT NULL DEFAULT 'Pantry',
    ADD COLUMN IF NOT EXISTS last_login_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS movement_monitoring_enabled BOOLEAN NOT NULL DEFAULT TRUE;

CREATE INDEX IF NOT EXISTS idx_employees_contact_number ON employees (contact_number);
CREATE INDEX IF NOT EXISTS idx_employees_assigned_floor ON employees (assigned_floor_name, is_active);

-- 2. OTP Verifications (Login & Two-Step App Logout)
CREATE TABLE IF NOT EXISTS otp_verifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(32) NOT NULL,
    phone_number VARCHAR(32) NOT NULL,
    purpose VARCHAR(24) NOT NULL CHECK (purpose IN ('LOGIN', 'APP_LOGOUT')),
    otp_hash TEXT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 5,
    resend_count INTEGER NOT NULL DEFAULT 1,
    verified_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_otp_lookup ON otp_verifications (phone_number, purpose, created_at DESC);

-- 3. User Sessions (Independent from Shift Sessions)
CREATE TABLE IF NOT EXISTS user_sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(32) NOT NULL,
    role VARCHAR(24) NOT NULL,
    token_hash TEXT NOT NULL UNIQUE,
    device_label VARCHAR(120) NOT NULL DEFAULT 'Android Mobile',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_user_sessions_emp ON user_sessions (employee_id, revoked_at);

-- 4. Dynamic Floor -> Area -> Location Hierarchy
CREATE TABLE IF NOT EXISTS floors (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(80) NOT NULL UNIQUE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS areas (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    floor_id UUID NOT NULL REFERENCES floors(id) ON DELETE CASCADE,
    name VARCHAR(80) NOT NULL,
    sort_order INTEGER NOT NULL DEFAULT 0,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (floor_id, name)
);
CREATE INDEX IF NOT EXISTS idx_areas_floor ON areas (floor_id, is_active, sort_order);

CREATE TABLE IF NOT EXISTS locations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    floor_id UUID NOT NULL REFERENCES floors(id) ON DELETE CASCADE,
    area_id UUID NOT NULL REFERENCES areas(id) ON DELETE CASCADE,
    name VARCHAR(80) NOT NULL,
    sort_order INTEGER NOT NULL DEFAULT 0,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (area_id, name)
);
CREATE INDEX IF NOT EXISTS idx_locations_area ON locations (area_id, is_active, sort_order);

-- 5. Staff Floor & Area Assignments + Immutable Assignment History
CREATE TABLE IF NOT EXISTS staff_floor_assignments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(32) NOT NULL,
    employee_name VARCHAR(120) NOT NULL,
    floor_id UUID NOT NULL REFERENCES floors(id) ON DELETE CASCADE,
    floor_name VARCHAR(80) NOT NULL,
    area_id UUID REFERENCES areas(id) ON DELETE SET NULL,
    area_name VARCHAR(80) NOT NULL DEFAULT 'General',
    assigned_by_code VARCHAR(32) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_staff_floor_assign_active ON staff_floor_assignments (floor_id, area_id, is_active);
CREATE INDEX IF NOT EXISTS idx_staff_floor_assign_emp ON staff_floor_assignments (employee_id, is_active);

CREATE TABLE IF NOT EXISTS assignment_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(32) NOT NULL,
    employee_name VARCHAR(120) NOT NULL,
    previous_floor_name VARCHAR(80),
    previous_area_name VARCHAR(80),
    new_floor_name VARCHAR(80),
    new_area_name VARCHAR(80),
    changed_by_code VARCHAR(32) NOT NULL,
    reason TEXT NOT NULL DEFAULT '',
    changed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_assignment_history_emp ON assignment_history (employee_id, changed_at DESC);

-- 6. Shifts (Server-Time 9-Hour Enforcement) & Emergency Unlocks
CREATE TABLE IF NOT EXISTS shifts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(32) NOT NULL,
    employee_name VARCHAR(120) NOT NULL,
    floor_id UUID REFERENCES floors(id) ON DELETE SET NULL,
    floor_name VARCHAR(80) NOT NULL,
    area_name VARCHAR(80) NOT NULL DEFAULT '',
    shift_date DATE NOT NULL DEFAULT CURRENT_DATE,
    server_login_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    device_local_login_at TIMESTAMPTZ,
    nine_hour_unlock_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() + INTERVAL '9 hours'),
    server_logout_at TIMESTAMPTZ,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'COMPLETED')),
    emergency_unlocked BOOLEAN NOT NULL DEFAULT FALSE,
    emergency_unlock_reason TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_shifts_emp_status ON shifts (employee_id, status, server_login_at DESC);
CREATE INDEX IF NOT EXISTS idx_shifts_floor_active ON shifts (floor_name, status);

CREATE TABLE IF NOT EXISTS emergency_unlocks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shift_id UUID NOT NULL REFERENCES shifts(id) ON DELETE CASCADE,
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(32) NOT NULL,
    employee_name VARCHAR(120) NOT NULL,
    admin_id UUID REFERENCES employees(id) ON DELETE SET NULL,
    admin_code VARCHAR(32) NOT NULL,
    reason TEXT NOT NULL,
    unlocked_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_emergency_unlocks_time ON emergency_unlocks (unlocked_at DESC);

-- 7. Admin-Manageable Complaint Categories
CREATE TABLE IF NOT EXISTS complaint_categories (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(80) NOT NULL UNIQUE,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO complaint_categories (name, sort_order) VALUES
    ('Plumbing', 1),
    ('Restroom Cleaning', 2),
    ('Pantry Hygiene', 3),
    ('Electrical', 4),
    ('Floor Mopping & Spill', 5),
    ('Workstation & Glass', 6),
    ('Trash & Bin Clearance', 7),
    ('Odor & Sanitization', 8),
    ('HVAC / Air Conditioning', 9),
    ('Other', 10)
ON CONFLICT (name) DO NOTHING;

-- 8. Master Complaints Table (9 Statuses + 5-min Work-Start & 15-min Completion SLA)
CREATE SEQUENCE IF NOT EXISTS complaint_ticket_seq START WITH 1 INCREMENT BY 1;

CREATE TABLE IF NOT EXISTS complaints (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    complaint_code VARCHAR(32) NOT NULL UNIQUE,
    floor_id UUID REFERENCES floors(id) ON DELETE SET NULL,
    floor_name VARCHAR(80) NOT NULL,
    area_id UUID REFERENCES areas(id) ON DELETE SET NULL,
    area_name VARCHAR(80) NOT NULL,
    location_id UUID REFERENCES locations(id) ON DELETE SET NULL,
    location_name VARCHAR(80) NOT NULL,
    category VARCHAR(80) NOT NULL,
    description TEXT NOT NULL,
    priority VARCHAR(16) NOT NULL DEFAULT 'HIGH' CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    status VARCHAR(32) NOT NULL DEFAULT 'SUBMITTED' CHECK (
        status IN (
            'SUBMITTED', 'PENDING', 'ASSIGNED', 'IN_PROGRESS',
            'START_TIME_OVERDUE', 'COMPLETION_TIME_OVERDUE',
            'ON_HOLD', 'RESOLVED', 'REJECTED'
        )
    ),
    reported_by_id UUID NOT NULL REFERENCES employees(id) ON DELETE RESTRICT,
    reported_by_code VARCHAR(32) NOT NULL,
    reported_by_name VARCHAR(120) NOT NULL,
    assigned_staff_id UUID REFERENCES employees(id) ON DELETE SET NULL,
    assigned_staff_code VARCHAR(32),
    assigned_staff_name VARCHAR(120),
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    start_deadline_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() + INTERVAL '5 minutes'),
    work_started_at TIMESTAMPTZ,
    completion_deadline_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    response_time_seconds INTEGER,
    completion_remarks TEXT NOT NULL DEFAULT '',
    admin_remarks TEXT NOT NULL DEFAULT '',
    before_photo_url TEXT,
    completion_photo_url TEXT,
    start_overdue_notified BOOLEAN NOT NULL DEFAULT FALSE,
    completion_overdue_notified BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_complaints_floor_status ON complaints (floor_name, status, submitted_at DESC);
CREATE INDEX IF NOT EXISTS idx_complaints_staff ON complaints (assigned_staff_id, status);
CREATE INDEX IF NOT EXISTS idx_complaints_reporter ON complaints (reported_by_id, submitted_at DESC);

CREATE TABLE IF NOT EXISTS complaint_assignments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    complaint_id UUID NOT NULL REFERENCES complaints(id) ON DELETE CASCADE,
    previous_staff_id UUID REFERENCES employees(id) ON DELETE SET NULL,
    previous_staff_code VARCHAR(32),
    assigned_staff_id UUID NOT NULL REFERENCES employees(id) ON DELETE RESTRICT,
    assigned_staff_code VARCHAR(32) NOT NULL,
    assigned_staff_name VARCHAR(120) NOT NULL,
    assigned_by_code VARCHAR(32) NOT NULL,
    assignment_type VARCHAR(24) NOT NULL DEFAULT 'CLAIM' CHECK (assignment_type IN ('CLAIM', 'ADMIN_ASSIGN', 'ADMIN_REASSIGN')),
    reason TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS complaint_photos (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    complaint_id UUID NOT NULL REFERENCES complaints(id) ON DELETE CASCADE,
    photo_type VARCHAR(24) NOT NULL CHECK (photo_type IN ('REPORT', 'COMPLETION')),
    file_name VARCHAR(255) NOT NULL,
    file_path TEXT NOT NULL,
    mime_type VARCHAR(64) NOT NULL,
    byte_size INTEGER NOT NULL,
    uploaded_by_id UUID NOT NULL REFERENCES employees(id) ON DELETE RESTRICT,
    uploaded_by_code VARCHAR(32) NOT NULL,
    uploaded_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_complaint_photos_cid ON complaint_photos (complaint_id, photo_type);

CREATE TABLE IF NOT EXISTS complaint_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    complaint_id UUID NOT NULL REFERENCES complaints(id) ON DELETE CASCADE,
    complaint_code VARCHAR(32) NOT NULL,
    event_type VARCHAR(48) NOT NULL,
    user_id UUID,
    user_code VARCHAR(32) NOT NULL,
    user_name VARCHAR(120) NOT NULL,
    details TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_complaint_history_cid ON complaint_history (complaint_id, created_at ASC);

-- 9. Push Notifications & Device Tokens
CREATE TABLE IF NOT EXISTS device_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(32) NOT NULL,
    platform VARCHAR(24) NOT NULL DEFAULT 'ANDROID',
    push_token TEXT NOT NULL UNIQUE,
    is_valid BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_device_tokens_emp ON device_tokens (employee_id, is_valid);

CREATE TABLE IF NOT EXISTS notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recipient_id UUID REFERENCES employees(id) ON DELETE CASCADE,
    recipient_role VARCHAR(24) NOT NULL,
    complaint_id UUID REFERENCES complaints(id) ON DELETE CASCADE,
    movement_alert_id UUID,
    title VARCHAR(180) NOT NULL,
    body TEXT NOT NULL,
    sound_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    delivery_status VARCHAR(24) NOT NULL DEFAULT 'QUEUED',
    read_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_notifications_recipient ON notifications (recipient_id, created_at DESC);

-- 10. Staff Movement Monitoring & 15-Minute Inactivity Alerts
CREATE TABLE IF NOT EXISTS movement_monitoring_settings (
    id VARCHAR(32) PRIMARY KEY DEFAULT 'default',
    is_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    inactivity_threshold_minutes INTEGER NOT NULL DEFAULT 15 CHECK (inactivity_threshold_minutes BETWEEN 3 AND 120),
    location_tolerance_meters DOUBLE PRECISION NOT NULL DEFAULT 15.0,
    monitoring_start_hour INTEGER NOT NULL DEFAULT 6,
    monitoring_end_hour INTEGER NOT NULL DEFAULT 23,
    check_frequency_seconds INTEGER NOT NULL DEFAULT 60,
    disabled_floors TEXT[] NOT NULL DEFAULT '{}',
    disabled_staff_codes TEXT[] NOT NULL DEFAULT '{}',
    alert_recipient_roles TEXT[] NOT NULL DEFAULT ARRAY['SUPERVISOR', 'ADMIN'],
    updated_by_code VARCHAR(32) NOT NULL DEFAULT 'SYSTEM',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO movement_monitoring_settings (id) VALUES ('default') ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS movement_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    shift_id UUID NOT NULL REFERENCES shifts(id) ON DELETE CASCADE,
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(32) NOT NULL,
    floor_name VARCHAR(80) NOT NULL,
    area_name VARCHAR(80) NOT NULL DEFAULT '',
    movement_detected BOOLEAN NOT NULL DEFAULT TRUE,
    data_availability VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE' CHECK (data_availability IN ('AVAILABLE', 'UNAVAILABLE', 'BATTERY_RESTRICTED')),
    motion_score DOUBLE PRECISION NOT NULL DEFAULT 0,
    accuracy_meters DOUBLE PRECISION,
    last_movement_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_movement_events_shift ON movement_events (shift_id, recorded_at DESC);

CREATE TABLE IF NOT EXISTS movement_alerts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    alert_code VARCHAR(32) NOT NULL UNIQUE,
    shift_id UUID NOT NULL REFERENCES shifts(id) ON DELETE CASCADE,
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(32) NOT NULL,
    employee_name VARCHAR(120) NOT NULL,
    floor_name VARCHAR(80) NOT NULL,
    area_name VARCHAR(80) NOT NULL,
    last_movement_at TIMESTAMPTZ NOT NULL,
    alert_created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    inactivity_minutes INTEGER NOT NULL DEFAULT 15,
    data_availability VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE',
    status VARCHAR(32) NOT NULL DEFAULT 'MOVEMENT_ALERT' CHECK (
        status IN (
            'MONITORING', 'MOVEMENT_ALERT', 'ACKNOWLEDGED',
            'CHECKED', 'MOVEMENT_RESUMED', 'ESCALATED', 'MONITORING_UNAVAILABLE'
        )
    ),
    supervisor_notified_code VARCHAR(32),
    acknowledged_by_code VARCHAR(32),
    acknowledged_at TIMESTAMPTZ,
    remarks TEXT NOT NULL DEFAULT '',
    escalated_at TIMESTAMPTZ,
    resolved_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_movement_alerts_status ON movement_alerts (status, alert_created_at DESC);
CREATE INDEX IF NOT EXISTS idx_movement_alerts_shift ON movement_alerts (shift_id, status);

CREATE TABLE IF NOT EXISTS movement_alert_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    alert_id UUID NOT NULL REFERENCES movement_alerts(id) ON DELETE CASCADE,
    event_type VARCHAR(48) NOT NULL,
    actor_code VARCHAR(32) NOT NULL,
    actor_name VARCHAR(120) NOT NULL,
    details TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_movement_alert_hist ON movement_alert_history (alert_id, created_at ASC);

-- 11. Seed Initial Dynamic Floors (Ground Floor..7th Floor) -> Areas -> Dependent Locations
DO $$
DECLARE
    fl_names TEXT[] := ARRAY[
        'Ground Floor', '1st Floor', '2nd Floor', '3rd Floor',
        '4th Floor', '5th Floor', '6th Floor', '7th Floor'
    ];
    fl_name TEXT;
    fl_idx INTEGER := 0;
    v_floor_id UUID;
    v_area_id UUID;
BEGIN
    FOREACH fl_name IN ARRAY fl_names LOOP
        INSERT INTO floors (name, sort_order, is_active)
        VALUES (fl_name, fl_idx, TRUE)
        ON CONFLICT (name) DO UPDATE SET sort_order = EXCLUDED.sort_order
        RETURNING id INTO v_floor_id;

        -- Restroom -> East Wing, West Wing
        INSERT INTO areas (floor_id, name, sort_order, is_active)
        VALUES (v_floor_id, 'Restroom', 1, TRUE)
        ON CONFLICT (floor_id, name) DO UPDATE SET sort_order = 1
        RETURNING id INTO v_area_id;

        INSERT INTO locations (floor_id, area_id, name, sort_order) VALUES
            (v_floor_id, v_area_id, 'East Wing', 1),
            (v_floor_id, v_area_id, 'West Wing', 2)
        ON CONFLICT (area_id, name) DO NOTHING;

        -- Pantry -> North, South
        INSERT INTO areas (floor_id, name, sort_order, is_active)
        VALUES (v_floor_id, 'Pantry', 2, TRUE)
        ON CONFLICT (floor_id, name) DO UPDATE SET sort_order = 2
        RETURNING id INTO v_area_id;

        INSERT INTO locations (floor_id, area_id, name, sort_order) VALUES
            (v_floor_id, v_area_id, 'North', 1),
            (v_floor_id, v_area_id, 'South', 2)
        ON CONFLICT (area_id, name) DO NOTHING;

        -- Workstation -> Zone A, Zone B, Zone C, Zone D
        INSERT INTO areas (floor_id, name, sort_order, is_active)
        VALUES (v_floor_id, 'Workstation', 3, TRUE)
        ON CONFLICT (floor_id, name) DO UPDATE SET sort_order = 3
        RETURNING id INTO v_area_id;

        INSERT INTO locations (floor_id, area_id, name, sort_order) VALUES
            (v_floor_id, v_area_id, 'Zone A', 1),
            (v_floor_id, v_area_id, 'Zone B', 2),
            (v_floor_id, v_area_id, 'Zone C', 3),
            (v_floor_id, v_area_id, 'Zone D', 4)
        ON CONFLICT (area_id, name) DO NOTHING;

        fl_idx := fl_idx + 1;
    END LOOP;
END $$;
