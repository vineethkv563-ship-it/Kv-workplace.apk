-- Migration 010: Multi-Admin Accounts Per Company, Duty Hours Phone Restrictions,
-- and Duty-Hours Application Battery Consumption Monitoring.
-- Strictly non-destructive: preserves all existing companies, staff, and Admin/Super Admin credentials.

-- 1. Multi-Admin quota & subscription metadata on companies (default 5 Admin accounts per company)
ALTER TABLE companies ADD COLUMN IF NOT EXISTS max_admin_accounts INTEGER NOT NULL DEFAULT 5;
ALTER TABLE companies ADD COLUMN IF NOT EXISTS subscription_plan VARCHAR(64) NOT NULL DEFAULT 'ENTERPRISE';
ALTER TABLE companies ADD COLUMN IF NOT EXISTS subscription_status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE';

-- 2. Admin activity & permission tracking on employees (preserves all existing password hashes)
ALTER TABLE employees ADD COLUMN IF NOT EXISTS last_login_at TIMESTAMPTZ;
ALTER TABLE employees ADD COLUMN IF NOT EXISTS admin_permissions_csv TEXT NOT NULL DEFAULT 'ALL';

-- 3. Duty Hours Phone Restriction Policy
CREATE TABLE IF NOT EXISTS duty_restriction_policies (
    id VARCHAR(64) PRIMARY KEY DEFAULT 'default',
    company_id VARCHAR(64),
    restrictions_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    shift_duration_minutes INTEGER NOT NULL DEFAULT 540,
    release_on_festival_mode BOOLEAN NOT NULL DEFAULT TRUE,
    allow_mobile_data_control BOOLEAN NOT NULL DEFAULT TRUE,
    allow_bluetooth_control BOOLEAN NOT NULL DEFAULT TRUE,
    allow_airplane_mode_control BOOLEAN NOT NULL DEFAULT TRUE,
    allow_sound_mode_control BOOLEAN NOT NULL DEFAULT TRUE,
    allow_volume_control BOOLEAN NOT NULL DEFAULT TRUE,
    allow_emergency_calls BOOLEAN NOT NULL DEFAULT TRUE,
    block_notification_shade BOOLEAN NOT NULL DEFAULT TRUE,
    block_settings_app BOOLEAN NOT NULL DEFAULT TRUE,
    block_recent_apps BOOLEAN NOT NULL DEFAULT TRUE,
    block_external_links BOOLEAN NOT NULL DEFAULT TRUE,
    block_clock_tampering BOOLEAN NOT NULL DEFAULT TRUE,
    updated_by_code VARCHAR(64) NOT NULL DEFAULT 'admin',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO duty_restriction_policies (id)
VALUES ('default')
ON CONFLICT (id) DO NOTHING;

-- 4. Duty-Hours Application-Wise Battery Consumption Records
CREATE TABLE IF NOT EXISTS battery_usage_records (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id VARCHAR(64) NOT NULL,
    company_name VARCHAR(160) NOT NULL,
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(64) NOT NULL,
    employee_name VARCHAR(160) NOT NULL,
    site_name VARCHAR(160) NOT NULL DEFAULT '',
    building_name VARCHAR(120) NOT NULL DEFAULT '',
    floor_name VARCHAR(120) NOT NULL DEFAULT '',
    date_key VARCHAR(16) NOT NULL,
    package_name VARCHAR(200) NOT NULL,
    app_name VARCHAR(160) NOT NULL,
    app_category VARCHAR(80) NOT NULL DEFAULT 'Other Installed App',
    is_unauthorized_app BOOLEAN NOT NULL DEFAULT FALSE,
    battery_percent DOUBLE PRECISION,
    estimated_mah DOUBLE PRECISION,
    attribution_status VARCHAR(32) NOT NULL DEFAULT 'DATA_UNAVAILABLE',
    foreground_minutes INTEGER NOT NULL DEFAULT 0,
    background_minutes INTEGER NOT NULL DEFAULT 0,
    device_battery_start_pct INTEGER NOT NULL DEFAULT -1,
    device_battery_end_pct INTEGER NOT NULL DEFAULT -1,
    monitoring_start_at TIMESTAMPTZ NOT NULL,
    monitoring_end_at TIMESTAMPTZ NOT NULL,
    device_model VARCHAR(120) NOT NULL DEFAULT '',
    android_version VARCHAR(64) NOT NULL DEFAULT '',
    enforcement_capability VARCHAR(64) NOT NULL DEFAULT 'PERSONAL_BYOD',
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_battery_usage_company_date ON battery_usage_records (company_id, date_key);
CREATE INDEX IF NOT EXISTS idx_battery_usage_employee ON battery_usage_records (employee_id, recorded_at DESC);

-- 5. Automated Supervisor Battery Alerts
CREATE TABLE IF NOT EXISTS battery_alerts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id VARCHAR(64) NOT NULL,
    company_name VARCHAR(160) NOT NULL,
    employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
    employee_code VARCHAR(64) NOT NULL,
    employee_name VARCHAR(160) NOT NULL,
    supervisor_code VARCHAR(64) NOT NULL DEFAULT '',
    supervisor_name VARCHAR(160) NOT NULL DEFAULT '',
    building_name VARCHAR(120) NOT NULL DEFAULT '',
    floor_name VARCHAR(120) NOT NULL DEFAULT '',
    package_name VARCHAR(200) NOT NULL,
    app_name VARCHAR(160) NOT NULL,
    battery_percent DOUBLE PRECISION,
    estimated_mah DOUBLE PRECISION,
    attribution_status VARCHAR(32) NOT NULL DEFAULT 'DATA_UNAVAILABLE',
    foreground_minutes INTEGER NOT NULL DEFAULT 0,
    monitoring_duration_minutes INTEGER NOT NULL DEFAULT 0,
    threshold_percent DOUBLE PRECISION NOT NULL DEFAULT 10.0,
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    message TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    acknowledged_by VARCHAR(64),
    acknowledged_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_battery_alerts_company_status ON battery_alerts (company_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_battery_alerts_supervisor ON battery_alerts (supervisor_code, status);

-- 6. Battery Monitoring Policy Per Company
CREATE TABLE IF NOT EXISTS battery_monitor_policies (
    company_id VARCHAR(64) PRIMARY KEY,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    unauthorized_battery_percent_threshold DOUBLE PRECISION NOT NULL DEFAULT 10.0,
    unauthorized_foreground_minutes_threshold INTEGER NOT NULL DEFAULT 20,
    notify_supervisor_on_excessive_usage BOOLEAN NOT NULL DEFAULT TRUE,
    duty_hours_only BOOLEAN NOT NULL DEFAULT TRUE,
    updated_by_code VARCHAR(64) NOT NULL DEFAULT 'SYSTEM',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO battery_monitor_policies (company_id)
VALUES ('DEFAULT')
ON CONFLICT (company_id) DO NOTHING;
