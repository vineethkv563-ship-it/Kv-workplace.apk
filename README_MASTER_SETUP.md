# KV Workplace — Staff Management, Shift Attendance, Floor-Wise Complaint & Movement Monitoring System

## Architecture Overview

1. **Android Mobile Application (`/app`)** — Kotlin + Jetpack Compose + Material 3 + Room v5 + WorkManager + Hardware-backed Keystore (`SecureVault`).
   - **Staff & Supervisor App**: Admin-provided Employee ID + Registered Mobile Number + 6-digit OTP login, separate two-step OTP Application Logout (preserving active shifts), 9-hour Shift Logout enforcement + Admin Emergency Shift Unlock, 4-step dynamic Complaint Reporting (`CMP-xxxx`), strict floor-wise complaint isolation, atomic `WORK IN PROGRESS` claim locking, 5-min start & 15-min completion SLA monitoring, mandatory camera completion photos, dedicated read-only **FLOOR STAFF DETAILS**, **STAFF MOVEMENT ALERTS**, and audible push notifications with deep links.
   - **Controlled BYOD Work Launcher (`WorkLauncherActivity`)**: Permanent default home launcher with approved work apps allowlist and atomic shift logout.
2. **Central Backend (`/backend`)** — NestJS + PostgreSQL (`pg` parameterized queries) + `scrypt` salted password hashing + HMAC-SHA256 OTP challenges + 15-second independent SLA & Movement Alert background monitor + Twilio/Webhook SMS + FCM audible push dispatch + magic-byte validated confined photo storage.
3. **Separate Admin Web Portal (`/admin-dashboard`)** — Responsive Next.js 15 + React 19 + Tailwind CSS sidebar application connected directly to the central backend APIs (Overview KPIs + floor charts + CSV exports, Staff Management, Dynamic Floors/Areas/Locations/Categories, Floor Staff Assignment + History, Active Shifts & Emergency Shift Unlock + Audit, Complaint Management + Reassignment + Photos, Movement Monitoring Settings & Alerts).
4. **PostgreSQL Migrations (`/database/migrations`)**:
   - `004_master_staff_complaint_movement_system.sql` provisions all master tables, indexes, and initial dynamic Floor -> Area -> Location defaults (Ground Floor through 7th Floor).

## Required Server Environment Variables

Copy `/backend/.env.example` to `/backend/.env` on your server and configure:
- `DATABASE_URL` — PostgreSQL connection string
- `JWT_SECRET` — Strong 32+ byte random secret for signing Admin/Staff Bearer tokens
- `OTP_SECRET` — Strong secret for HMAC-SHA256 OTP digests
- `ADMIN_BOOTSTRAP_ID` / `ADMIN_BOOTSTRAP_PASSWORD` — Initial Admin credentials (hashed with `scrypt` on bootstrap)
- `CORS_ALLOWED_ORIGINS` — Comma-separated allowlist for the Admin Web Portal origin
- `SMS_PROVIDER` (`webhook` or `twilio`) + provider credentials for live OTP SMS delivery
- `FCM_SERVICE_ACCOUNT_JSON` (or `FCM_SERVER_KEY`) for live Android push notifications with sound

> Never commit `.env` files or secrets to version control.

## Running Backend & Admin Web Portal

```bash
# 1. Apply PostgreSQL migration
psql "$DATABASE_URL" -f database/migrations/004_master_staff_complaint_movement_system.sql

# 2. Start Central NestJS Backend (default port 4000)
cd backend && npm install && npm run build && npm run start:prod

# 3. Start Separate Admin Web Portal (default port 3000)
cd admin-dashboard && npm install && NEXT_PUBLIC_API_URL=http://localhost:4000 npm run build && npm run start
```

## Key Central Backend Endpoints

- **Auth & Sessions**: `POST /api/v1/auth/otp/request`, `POST /api/v1/auth/otp/verify`, `POST /api/v1/auth/logout/otp/request`, `POST /api/v1/auth/logout/otp/verify`, `POST /api/v1/auth/admin/login`, `GET /api/v1/time`
- **Shifts & 9-Hour Lock**: `POST /api/v1/shifts/login`, `POST /api/v1/shifts/logout`, `GET /api/v1/shifts/current`, `POST /api/v1/admin/shifts/:shiftId/emergency-unlock`, `GET /api/v1/admin/emergency-unlocks`
- **Dynamic Floors / Areas / Locations / Categories**: `GET/POST/PATCH /api/v1/config/floors`, `/areas`, `/locations`, `/categories`
- **Floor Staff Details & Admin Assignment**: `GET /api/v1/supervisor/floor-staff` (read-only), `GET/POST /api/v1/admin/floor-assignments`, `GET /api/v1/admin/assignment-history`
- **Floor-Wise Complaints & SLA**: `POST /api/v1/complaints`, `GET /api/v1/complaints`, `POST /api/v1/complaints/:id/claim`, `POST /api/v1/complaints/:id/complete`, `PATCH /api/v1/admin/complaints/:id`, `GET /api/v1/complaints/:id/history`
- **Movement Monitoring**: `GET/PUT /api/v1/admin/movement-settings`, `POST /api/v1/movement/heartbeat`, `GET /api/v1/movement/alerts`, `POST /api/v1/movement/alerts/:id/action`
- **Admin Dashboard**: `GET /api/v1/admin/dashboard-summary`

## Running Android Automated Acceptance Tests

```bash
gradle :app:testDebugUnitTest
```
