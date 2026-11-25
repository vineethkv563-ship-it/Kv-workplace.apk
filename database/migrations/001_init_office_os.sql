-- Office OS - PostgreSQL 16 Enterprise Schema Migration (001)
-- UUID primary keys, composite indexes, audit trail, and BYOD privacy-by-design columns.

CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS "pgcrypto";

CREATE TABLE IF NOT EXISTS employees (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    employee_code VARCHAR(32) NOT NULL UNIQUE,
    full_name VARCHAR(160) NOT NULL,
    department VARCHAR(100) NOT NULL,
    designation VARCHAR(120) NOT NULL,
    shift_name VARCHAR(80) NOT NULL DEFAULT 'Day Shift 09:00-18:00',
    shift_start_hour SMALLINT NOT NULL DEFAULT 9,
    shift_start_minute SMALLINT NOT NULL DEFAULT 0,
    shift_end_hour SMALLINT NOT NULL DEFAULT 18,
    shift_end_minute SMALLINT NOT NULL DEFAULT 0,
    password_hash TEXT NOT NULL,
    role VARCHAR(16) NOT NULL CHECK (role IN ('EMPLOYEE', 'ADMIN')),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    work_profile_required BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS geofence_sites (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    name VARCHAR(160) NOT NULL,
    address TEXT NOT NULL,
    latitude DOUBLE PRECISION NOT NULL,
    longitude DOUBLE PRECISION NOT NULL,
    radius_meters DOUBLE PRECISION NOT NULL DEFAULT 350.0,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS attendance_sessions (
    id UUID PRIMARY KEY,
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(32) NOT NULL,
    date_key DATE NOT NULL,
    clock_in_at TIMESTAMPTZ NOT NULL,
    clock_out_at TIMESTAMPTZ,
    break_minutes INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL CHECK (status IN ('ACTIVE', 'ON_BREAK', 'COMPLETED')),
    clock_in_lat DOUBLE PRECISION,
    clock_in_lng DOUBLE PRECISION,
    within_geofence BOOLEAN NOT NULL DEFAULT FALSE,
    site_name VARCHAR(160) NOT NULL,
    is_late BOOLEAN NOT NULL DEFAULT FALSE,
    synced_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_attendance_emp_date ON attendance_sessions (employee_id, date_key DESC);
CREATE INDEX IF NOT EXISTS idx_attendance_status ON attendance_sessions (status, clock_in_at DESC);

CREATE TABLE IF NOT EXISTS location_pings (
    id UUID PRIMARY KEY,
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    session_id UUID REFERENCES attendance_sessions(id) ON DELETE SET NULL,
    latitude DOUBLE PRECISION NOT NULL,
    longitude DOUBLE PRECISION NOT NULL,
    accuracy_meters REAL NOT NULL,
    distance_to_site_meters DOUBLE PRECISION NOT NULL,
    within_geofence BOOLEAN NOT NULL,
    provider VARCHAR(32) NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_location_emp_time ON location_pings (employee_id, recorded_at DESC);

CREATE TABLE IF NOT EXISTS call_duration_logs (
    id UUID PRIMARY KEY,
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    session_id UUID REFERENCES attendance_sessions(id) ON DELETE SET NULL,
    direction VARCHAR(16) NOT NULL CHECK (direction IN ('OUTBOUND', 'INBOUND')),
    category VARCHAR(32) NOT NULL,
    duration_seconds BIGINT NOT NULL CHECK (duration_seconds >= 0),
    source VARCHAR(32) NOT NULL,
    started_at TIMESTAMPTZ NOT NULL,
    ended_at TIMESTAMPTZ NOT NULL,
    privacy_masked BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE INDEX IF NOT EXISTS idx_calls_emp_time ON call_duration_logs (employee_id, started_at DESC);

CREATE TABLE IF NOT EXISTS managed_devices (
    id VARCHAR(80) PRIMARY KEY,
    employee_id UUID NOT NULL UNIQUE REFERENCES employees(id) ON DELETE CASCADE,
    device_model VARCHAR(120) NOT NULL,
    manufacturer VARCHAR(80) NOT NULL,
    android_version VARCHAR(40) NOT NULL,
    security_patch VARCHAR(40) NOT NULL,
    is_work_profile BOOLEAN NOT NULL DEFAULT FALSE,
    is_screen_lock_secured BOOLEAN NOT NULL DEFAULT FALSE,
    is_encrypted BOOLEAN NOT NULL DEFAULT FALSE,
    compliance_status VARCHAR(24) NOT NULL,
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS security_audit_logs (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    actor_code VARCHAR(32) NOT NULL,
    action VARCHAR(64) NOT NULL,
    detail TEXT NOT NULL,
    severity VARCHAR(16) NOT NULL DEFAULT 'INFO',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS supervisor_deployments (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    full_name VARCHAR(160) NOT NULL,
    role_title VARCHAR(120) NOT NULL,
    department VARCHAR(100) NOT NULL,
    phone_number VARCHAR(32) NOT NULL,
    shift_type VARCHAR(24) NOT NULL CHECK (shift_type IN ('PRESENT_SHIFT', 'STAFF_SHIFT', 'NEXT_SHIFT')),
    shift_window VARCHAR(80) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS allowed_work_apps (
    id VARCHAR(64) PRIMARY KEY,
    app_key VARCHAR(32) NOT NULL UNIQUE,
    display_name VARCHAR(80) NOT NULL,
    description TEXT NOT NULL,
    is_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order SMALLINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_audit_created ON security_audit_logs (created_at DESC);

-- Backup & Recovery Reference:
-- Backup:  pg_dump -U officeos -F c -f kv_workplace_backup_$(date +%F).dump office_os
-- Restore: pg_restore -U officeos -d office_os --clean --if-exists kv_workplace_backup.dump
