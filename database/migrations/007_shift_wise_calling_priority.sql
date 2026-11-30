-- Migration 007: Shift-Wise Calling Priority & Gender-Matched On-Duty Supervisor Contacts
-- Non-destructive additive migration preserving all existing KV Workplace tables and records.

ALTER TABLE employees
    ADD COLUMN IF NOT EXISTS gender VARCHAR(16) NOT NULL DEFAULT 'MALE';

CREATE INDEX IF NOT EXISTS idx_employees_company_role_gender_active
    ON employees (company_code, role, gender, is_active);

CREATE TABLE IF NOT EXISTS shift_contact_directory (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_code VARCHAR(64) NOT NULL DEFAULT 'KV-ENTERPRISE',
    shift_name VARCHAR(64) NOT NULL, -- Morning Shift / Afternoon Shift / Night Shift
    contact_type VARCHAR(24) NOT NULL, -- SHIFT_MOBILE / SUPERVISOR
    supervisor_gender VARCHAR(16) NOT NULL DEFAULT 'ALL', -- ALL (for Shift Mobile) / FEMALE (Ladies) / MALE (Gents)
    contact_name VARCHAR(160) NOT NULL,
    role_title VARCHAR(120) NOT NULL DEFAULT 'Shift Contact',
    phone_number VARCHAR(32) NOT NULL,
    shift_window VARCHAR(64) NOT NULL DEFAULT '07:00 – 16:00',
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    updated_by_code VARCHAR(64) NOT NULL DEFAULT 'SYSTEM',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_shift_contact_type CHECK (contact_type IN ('SHIFT_MOBILE', 'SUPERVISOR')),
    CONSTRAINT chk_shift_supervisor_gender CHECK (supervisor_gender IN ('ALL', 'FEMALE', 'MALE'))
);

CREATE INDEX IF NOT EXISTS idx_shift_contact_lookup
    ON shift_contact_directory (company_code, shift_name, contact_type, supervisor_gender, is_active);

-- Seed default shift-wise mobile numbers and gender-matched supervisors if table is empty
INSERT INTO shift_contact_directory (
    company_code, shift_name, contact_type, supervisor_gender, contact_name, role_title, phone_number, shift_window, is_active
)
SELECT * FROM (
    VALUES
        ('KV-ENTERPRISE', 'Morning Shift', 'SHIFT_MOBILE', 'ALL', 'Morning Shift Mobile Desk', 'Current Shift Mobile', '+91 9876500100', '07:00 – 16:00', TRUE),
        ('KV-ENTERPRISE', 'Afternoon Shift', 'SHIFT_MOBILE', 'ALL', 'Afternoon Shift Mobile Desk', 'Current Shift Mobile', '+91 9876500200', '14:00 – 23:00', TRUE),
        ('KV-ENTERPRISE', 'Night Shift', 'SHIFT_MOBILE', 'ALL', 'Night Shift Mobile Desk', 'Current Shift Mobile', '+91 9876500300', '22:00 – 07:00', TRUE),
        ('KV-ENTERPRISE', 'Morning Shift', 'SUPERVISOR', 'FEMALE', 'Meera Krishnan (SUP-102)', 'On-Duty Ladies Supervisor', '+91 9876540102', '07:00 – 16:00', TRUE),
        ('KV-ENTERPRISE', 'Morning Shift', 'SUPERVISOR', 'MALE', 'Rajesh Verma (SUP-101)', 'On-Duty Gents Supervisor', '+91 9876540101', '07:00 – 16:00', TRUE),
        ('KV-ENTERPRISE', 'Afternoon Shift', 'SUPERVISOR', 'FEMALE', 'Lakshmi Menon (SUP-104)', 'On-Duty Ladies Supervisor', '+91 9876540104', '14:00 – 23:00', TRUE),
        ('KV-ENTERPRISE', 'Afternoon Shift', 'SUPERVISOR', 'MALE', 'Arjun Dev (SUP-103)', 'On-Duty Gents Supervisor', '+91 9876540103', '14:00 – 23:00', TRUE),
        ('KV-ENTERPRISE', 'Night Shift', 'SUPERVISOR', 'FEMALE', 'Shalini Rao (SUP-106)', 'On-Duty Ladies Supervisor', '+91 9876540106', '22:00 – 07:00', TRUE),
        ('KV-ENTERPRISE', 'Night Shift', 'SUPERVISOR', 'MALE', 'Vikram Singh (SUP-105)', 'On-Duty Gents Supervisor', '+91 9876540105', '22:00 – 07:00', TRUE)
) AS seed_data(company_code, shift_name, contact_type, supervisor_gender, contact_name, role_title, phone_number, shift_window, is_active)
WHERE NOT EXISTS (SELECT 1 FROM shift_contact_directory LIMIT 1);
