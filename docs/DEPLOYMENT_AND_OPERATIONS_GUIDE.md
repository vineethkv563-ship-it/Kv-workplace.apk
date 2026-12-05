# KV Workplace — Centralized Backend, Database & Deployment Operations Guide

This guide documents production deployment, cloud hosting, PostgreSQL setup, automated backups & recovery, API integration, and maintenance procedures for the unified **KV Workplace** ecosystem (Android Mobile App + Centralized NestJS API + Next.js Admin Management Website).

---

## 1. System Architecture Overview

All three components operate against one centralized PostgreSQL database with strict multi-company tenant isolation (`company_id` enforced on every query and JWT claim):

| Component | Path | Technology | Purpose |
|---|---|---|---|
| Android App | `/app` | Kotlin, Jetpack Compose, Room (offline-first cache), Retrofit/Moshi (`v1.2.0` / `versionCode 2`) | Staff, Supervisor, Company Admin, and Super Admin mobile portals |
| Backend API | `/backend` | Node.js 20+, NestJS, TypeScript, `pg` (parameterized SQL), JWT + scrypt (`v1.2.0`) | Centralized auth, multi-tenant RBAC, shift/geofence enforcement, Excel import/export, authenticated uploads, sync |
| Admin Website | `/admin-dashboard` | Next.js 15 (App Router), React 19, Tailwind CSS (`v1.2.0`) | Super Admin & Company Admin web management console |
| SQL Migrations | `/database/migrations` | PostgreSQL 15+ (`000` through `013` — 15 ordered files) | Deterministic, non-destructive additive schema migrations tracked in `schema_migrations` |
| Firebase Rules | `/firestore.rules`, `/storage.rules` | Firestore + Cloud Storage Security Rules | Multi-tenant company isolation, isolated `role_secrets/proofs`, image MIME & 8 MB caps |

---

## 2. Database Setup & Deterministic Migration Pipeline

1. Provision a managed PostgreSQL 15+ instance (e.g., Cloud SQL for PostgreSQL, Amazon RDS, or Render/Neon PostgreSQL) with TLS (`sslmode=require`) enabled.
2. Verify migration ordering & checksums (zero prefix collisions across all 15 files):

```bash
node database/migrate.js --verify-only
```

3. Apply all pending migrations transactionally using the deterministic runner (which records applied SHA-256 checksums in `schema_migrations`):

```bash
export DATABASE_URL="postgres://<user>:<password>@<host>:5432/kv_workplace?sslmode=require"
node database/migrate.js
```

Exact ordered migration manifest (`000` through `013`):
1. `000_schema_migrations.sql`
2. `001_init_office_os.sql`
3. `002_housekeeping_module.sql`
4. `003_profile_and_authorized_apps.sql`
5. `004_master_staff_complaint_movement_system.sql`
6. `005_app_updates_version_management.sql`
7. `005b_duty_festival_mode_and_master_roster.sql` *(renamed from colliding `005_` prefix)*
8. `006_master_staff_roster_feedback_multitenant.sql`
9. `007_shift_wise_calling_priority.sql`
10. `008_enterprise_portals_roster_ai_reset.sql`
11. `009_multi_tenant_company_verification.sql`
12. `010_multi_admin_duty_restrictions_battery.sql`
13. `011_centralized_master_ecosystem.sql`
14. `012_centralized_rbac_site_and_company_themes.sql`
15. `013_security_hardening_tenant_isolation.sql` *(adds `upload_file_registry`, `revoked_sessions`, and tenant indexes)*

---

## 3. Environment Variables (Backend & Admin Website)

Configure secrets via your cloud host's Secret Manager (never commit `.env` files to source control). In `NODE_ENV=production`, the NestJS backend **fails closed on startup** if `DATABASE_URL` is missing, `JWT_SECRET` is weak (<32 chars), or `CORS_ORIGIN` is missing/`*`.

### Backend (`/backend`)
- `NODE_ENV=production`
- `PORT=4000`
- `DATABASE_URL=postgres://...`
- `JWT_SECRET=<minimum-32-character-random-secret>`
- `CORS_ORIGIN=https://admin.yourcompany.com` *(comma-separated explicit origins; `*` is rejected in production)*
- `DEFAULT_STAFF_INITIAL_PASSWORD=<strong-initial-password>` *(required in production; never falls back to dev password)*
- `UPLOAD_DIR=/var/data/kv-workplace/uploads`
- `OTP_EXPIRY_MINUTES=5`
- Optional SMS OTP gateway (required for live SMS delivery): `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM_NUMBER` (or `SMS_WEBHOOK_URL` + `SMS_WEBHOOK_TOKEN`)
- Optional Push Notifications: `FCM_SERVER_KEY` (or FCM HTTP v1 service account credentials)

### Admin Website (`/admin-dashboard`)
- `NEXT_PUBLIC_API_URL=https://api.yourcompany.com`
- Optional Firebase Web SDK keys for Live Cloud Sync mode (`NEXT_PUBLIC_FIREBASE_API_KEY`, `NEXT_PUBLIC_FIREBASE_APP_ID`, etc.)

---

## 4. Production Hosting & Deployment

### Option A: Cloud Run / Docker (Recommended)
1. Build and deploy `/backend` (`npm ci && npm run build && npm run start`) behind HTTPS with automatic TLS certificates and health check on `GET /api/v1/health`.
2. Build and deploy `/admin-dashboard` with explicit `NODE_ENV=production`:
   ```bash
   npm --prefix admin-dashboard ci
   npm --prefix admin-dashboard run typecheck
   NODE_ENV=production npm --prefix admin-dashboard run build
   npm --prefix admin-dashboard run start
   ```
   *(Note: Setting `NODE_ENV=production` explicitly prevents Next.js 15 prerender failures in containers with custom `NODE_ENV` values.)*
3. Deploy updated Firebase security rules:
   - Firestore: `firebase deploy --only firestore:rules`
   - Cloud Storage (after enabling Firebase Storage bucket in Firebase Console): `firebase deploy --only storage`
4. In the Android release build (`v1.2.0` / `versionCode 2`), cleartext HTTP is blocked globally via `res/xml/network_security_config.xml`. Configure the Backend API Base URL (`https://api.yourcompany.com/`) in Super Admin → Developer Settings and verify with **Test Connection**.

### Option B: Linux VM (Ubuntu + systemd + Nginx + Certbot)
1. Run PostgreSQL 15+ locally or on managed DB.
2. Run NestJS backend on `127.0.0.1:4000` and Next.js dashboard on `127.0.0.1:3000` via `systemd` or `pm2`.
3. Terminate HTTPS at Nginx with TLS 1.2+, HSTS, and reverse-proxy `/api/` to `:4000` and `/` to `:3000`.

---

## 5. Backup, Recovery & Data Preservation

- **Automated Verified Daily Backups**: Schedule `./database/backup_and_verify.sh` via cron/Cloud Scheduler:
  ```bash
  DATABASE_URL="postgres://..." BACKUP_DIR="/var/backups/kv-workplace" RETENTION_DAYS=30 ./database/backup_and_verify.sh
  ```
  The script creates a compressed `pg_dump --format=custom` dump, verifies archive readability via `pg_restore --list`, computes and checks its SHA-256 checksum, and prunes expired snapshots.
- **Restore Procedure**:
  ```bash
  sha256sum --check kv_workplace_YYYYMMDDTHHMMSSZ.dump.sha256
  pg_restore --clean --if-exists --no-owner --dbname="$DATABASE_URL" kv_workplace_YYYYMMDDTHHMMSSZ.dump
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
