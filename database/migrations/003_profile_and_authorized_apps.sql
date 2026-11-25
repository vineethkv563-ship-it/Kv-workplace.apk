-- Migration 003: Employee Official Profile Columns, Family & Emergency Contacts,
-- Profile Change History, and Administrator-Managed Authorized Applications

ALTER TABLE employees
  ADD COLUMN IF NOT EXISTS photo_path TEXT,
  ADD COLUMN IF NOT EXISTS company_name TEXT NOT NULL DEFAULT 'KV Workplace Facilities Pvt. Ltd.',
  ADD COLUMN IF NOT EXISTS work_location TEXT NOT NULL DEFAULT 'KV Workplace HQ – Main Tower',
  ADD COLUMN IF NOT EXISTS contact_number TEXT NOT NULL DEFAULT '+1-555-010-2000',
  ADD COLUMN IF NOT EXISTS official_email TEXT NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS date_of_joining TEXT NOT NULL DEFAULT '2024-06-15',
  ADD COLUMN IF NOT EXISTS reporting_supervisor TEXT NOT NULL DEFAULT 'Priya Nair (SUP-101)';

CREATE TABLE IF NOT EXISTS family_emergency_contacts (
  id TEXT PRIMARY KEY,
  employee_id TEXT NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
  employee_code TEXT NOT NULL,
  member_name TEXT NOT NULL,
  relationship TEXT NOT NULL,
  emergency_phone TEXT NOT NULL,
  alternative_phone TEXT NOT NULL DEFAULT '',
  residential_address TEXT NOT NULL DEFAULT '',
  additional_contact_name TEXT NOT NULL DEFAULT '',
  additional_contact_phone TEXT NOT NULL DEFAULT '',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_family_contacts_employee
  ON family_emergency_contacts (employee_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS profile_change_history (
  id TEXT PRIMARY KEY,
  employee_id TEXT NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
  employee_code TEXT NOT NULL,
  actor_code TEXT NOT NULL,
  actor_role TEXT NOT NULL,
  action TEXT NOT NULL,
  summary TEXT NOT NULL,
  changed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_profile_history_employee
  ON profile_change_history (employee_id, changed_at DESC);

CREATE TABLE IF NOT EXISTS allowed_work_apps (
  id TEXT PRIMARY KEY,
  app_key TEXT NOT NULL UNIQUE,
  display_name TEXT NOT NULL,
  description TEXT NOT NULL DEFAULT '',
  category TEXT NOT NULL DEFAULT 'Corporate Apps',
  package_name TEXT NOT NULL DEFAULT '',
  working_hours_only BOOLEAN NOT NULL DEFAULT TRUE,
  is_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  is_custom BOOLEAN NOT NULL DEFAULT FALSE,
  sort_order INT NOT NULL DEFAULT 0,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
