# KV Workplace — Centralized Backend, Database & Deployment Operations Guide

This guide documents production deployment, cloud hosting, PostgreSQL setup, automated backups & recovery, API integration, and maintenance procedures for the unified **KV Workplace** ecosystem (Android Mobile App + Centralized NestJS API + Next.js Admin Management Website).

---

## 1. System Architecture Overview

All three components operate against one centralized PostgreSQL database with strict multi-company tenant isolation (`company_id` enforced on every query and JWT claim):

| Component | Path | Technology | Purpose |
|---|---|---|---|
| Android App | `/app` | Kotlin, Jetpack Compose, Room v10 (offline-first cache), Retrofit/Moshi | Staff, Supervisor, Company Admin, and Super Admin mobile portals |
| Backend API | `/backend` | Node.js 20+, NestJS, TypeScript, `pg` (parameterized SQL), JWT + scrypt | Centralized auth, multi-tenant RBAC, shift/geofence enforcement, Excel import/export, sync |
| Admin Website | `/admin-dashboard` | Next.js (App Router), React, Tailwind CSS | Super Admin & Company Admin web management console |
| SQL Migrations | `/database/migrations` | PostgreSQL 15+ (`001` through `011`) | Non-destructive additive schema migrations |

---

## 2. Database Setup & Migration Order

1. Provision a managed PostgreSQL 15+ instance (e.g., Cloud SQL for PostgreSQL, Amazon RDS, or Render/Neon PostgreSQL) with TLS (`sslmode=require`) enabled.
2. Apply migrations in exact numerical order (never skip or drop tables):

```bash
export DATABASE_URL="postgres://<user>:<password>@<host>:5432/kv_workplace?sslmode=require"

psql "$DATABASE_URL" -f database/migrations/001_init_office_os.sql
psql "$DATABASE_URL" -f database/migrations/002_housekeeping_module.sql
psql "$DATABASE_URL" -f database/migrations/003_profile_and_authorized_apps.sql
psql "$DATABASE_URL" -f database/migrations/004_master_staff_complaint_movement_system.sql
psql "$DATABASE_URL" -f database/migrations/005_app_updates_version_management.sql
psql "$DATABASE_URL" -f database/migrations/005_duty_festival_mode_and_master_roster.sql
psql "$DATABASE_URL" -f database/migrations/006_master_staff_roster_feedback_multitenant.sql
psql "$DATABASE_URL" -f database/migrations/007_shift_wise_calling_priority.sql
psql "$DATABASE_URL" -f database/migrations/008_enterprise_portals_roster_ai_reset.sql
psql "$DATABASE_URL" -f database/migrations/009_multi_tenant_company_verification.sql
psql "$DATABASE_URL" -f database/migrations/010_multi_admin_duty_restrictions_battery.sql
psql "$DATABASE_URL" -f database/migrations/011_centralized_master_ecosystem.sql
```

Migration `011` seeds Carelon's (`comp-carelon`) initial structure non-destructively (`ON CONFLICT DO NOTHING`):
- **Workstation Zones**: `Zone A`, `Zone B`, `Zone C`, `Zone D`
- **Pantry Wings**: `North Wing Pantry`, `South Wing Pantry`
- **Restroom Wings**: `East Wing Restroom` & `West Wing Restroom` (`Male`, `Female`, `Inclusive`)
- **Campus Geofence** & **Priority-Ordered Shift Mobile Numbers**

---

## 3. Environment Variables (Backend & Admin Website)

Configure secrets via your cloud host's Secret Manager (never commit `.env` files to source control):

### Backend (`/backend`)
- `PORT=4000`
- `DATABASE_URL=postgres://...`
- `JWT_SECRET=<minimum-32-character-random-secret>`
- `CORS_ALLOWED_ORIGINS=https://admin.yourcompany.com`
- `UPLOAD_DIR=/var/data/kv-workplace/uploads`
- `OTP_EXPIRY_MINUTES=5`
- Optional SMS OTP gateway: `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM_NUMBER` (or `SMS_WEBHOOK_URL` + `SMS_WEBHOOK_TOKEN`)
- Optional Push Notifications: `FCM_SERVER_KEY`

### Admin Website (`/admin-dashboard`)
- `NEXT_PUBLIC_API_URL=https://api.yourcompany.com`

---

## 4. Production Hosting & Deployment

### Option A: Cloud Run / Docker (Recommended)
1. Build and deploy `/backend` behind HTTPS with automatic TLS certificates and health check on `GET /api/v1/health`.
2. Build and deploy `/admin-dashboard` (`npm ci && npm run build && npm run start`) pointing `NEXT_PUBLIC_API_URL` to the deployed backend HTTPS URL.
3. In the Android app (Super Admin → Developer Settings), configure the Backend API Base URL (`https://api.yourcompany.com/`) and verify with **Test Connection**. All dynamic floor/zone/wing, Shift Mobile, and campus geofence updates then sync automatically via `GET /api/v1/central/sync/bundle` without needing a new APK.

### Option B: Linux VM (Ubuntu + systemd + Nginx + Certbot)
1. Run PostgreSQL 15+ locally or on managed DB.
2. Run NestJS backend on `127.0.0.1:4000` and Next.js dashboard on `127.0.0.1:3000` via `systemd` or `pm2`.
3. Terminate HTTPS at Nginx with TLS 1.2+, HSTS, and reverse-proxy `/api/` to `:4000` and `/` to `:3000`.

---

## 5. Backup, Recovery & Data Preservation

- **Automated Daily Backups**: Schedule encrypted `pg_dump --format=custom` snapshots every 24 hours (plus continuous WAL archiving / Point-In-Time Recovery on Cloud SQL / RDS).
- **Retention**: Retain daily snapshots for 30 days and monthly snapshots for 12 months in an encrypted object bucket.
- **Restore Procedure**:
  ```bash
  pg_restore --clean --if-exists --no-owner --dbname="$DATABASE_URL" backup_YYYYMMDD.dump
  ```
- **Credential Protection**: Never run destructive resets on `employees`, `admin_accounts`, or `company_floor_structures`. Deactivate obsolete zones/wings (`is_active = FALSE`) rather than deleting rows so historical attendance and complaint records remain intact.

---

## 6. Centralized API Reference (`/api/v1/central`)

All endpoints require `Authorization: Bearer <JWT>` and strictly enforce company isolation (`assertTenantScope`) and role checks on the backend:

| Method & Path | Role | Purpose |
|---|---|---|
| `GET /api/v1/central/sync/bundle?companyId=...` | Authenticated | Zero-APK Android auto-sync bundle (floors/zones/wings, shift mobiles, campus geofence, live supervisor shift reports) |
| `GET /api/v1/central/floor-structures` | Authenticated (tenant-scoped) | List active company workstation zones, pantry wings, restroom wings |
| `POST /api/v1/central/floor-structures` | **Super Admin Only** | Create or edit dynamic floor/zone/wing (including Male/Female/Inclusive restrooms) |
| `PATCH /api/v1/central/floor-structures/:id/status` | **Super Admin Only** | Activate or deactivate area while preserving historical records |
| `GET /api/v1/central/floor-structures/excel/template` | **Super Admin Only** | Download CSV/Excel bulk import template |
| `POST /api/v1/central/floor-structures/excel/preview` | **Super Admin Only** | Validate bulk import with duplicate detection & row error reporting |
| `POST /api/v1/central/floor-structures/excel/confirm` | **Super Admin Only** | Commit validated bulk import with audit logging |
| `GET /api/v1/central/floor-structures/excel/export` | **Super Admin Only** | Export company or platform floor structures |
| `GET /api/v1/central/shift-mobiles` | Authenticated (tenant-scoped) | List ordered Shift Mobile Numbers (Priority 1 always first for all staff) |
| `POST /api/v1/central/shift-mobiles` | Admin / Super Admin | Add, edit, reorder, or deactivate Shift Mobile Numbers |
| `DELETE /api/v1/central/shift-mobiles/:id` | Admin / Super Admin | Remove a Shift Mobile Number |
| `GET /api/v1/central/campus-geofence` | Authenticated (tenant-scoped) | Read active company campus perimeter |
| `PUT /api/v1/central/campus-geofence` | **Super Admin Only** | Configure per-company campus coordinates, radius, accuracy & mock-GPS rules |
| `POST /api/v1/central/campus-geofence/validate` | Authenticated | Fail-closed server-side Shift Login campus validation |
| `POST /api/v1/central/supervisor-shift-reports` | Supervisor / Admin | Report Supervisor On Duty for `1st Shift` / `2nd Shift` / `3rd Shift` (blocks duplicates) |
| `PATCH /api/v1/central/supervisor-shift-reports/:id/complete` | Supervisor / Admin | Mark active Supervisor shift as `SHIFT_COMPLETED` |
| `PATCH /api/v1/central/supervisor-shift-reports/:id/correct` | Admin / Super Admin | Authorized Admin correction with field-level audit entry |
| `GET /api/v1/central/supervisor-shift-board` | Authenticated (tenant-scoped) | Live board: On Duty, Upcoming Expected (confirmed schedule only), Not Reported, Completed |
| `GET /api/v1/central/activity-audits` | Admin / Super Admin | Field-level activity audit history (`old_value` -> `new_value`, actor, timestamp) |
| `GET /api/v1/admin/system-info` | **Super Admin Only** | Developer Settings & deployment diagnostics (HTTP 403 for normal Company Admins) |

---

## 7. Security & Maintenance Checklist

- **Developer Settings Isolation**: Strictly visible and accessible ONLY to Super Admin on Android, Web Dashboard, and Backend APIs (HTTP 403 for normal Company Admins, Supervisors, and Staff).
- **Staff Portal Hygiene**: No Battery Drain or Battery Optimization controls are shown in Staff login; legitimate background monitoring stays strictly in Admin/Super Admin analytics.
- **Fail-Closed Campus Login**: Shift login fails closed whenever GPS is off, permission is denied, location is unavailable, GPS accuracy exceeds threshold, mock GPS is detected, or coordinates are outside the company campus radius.
- **Routine Maintenance**: Monitor `/api/v1/health`, review `field_activity_audits` weekly, rotate `JWT_SECRET` on scheduled security cycles, and keep Node.js / PostgreSQL patched.
