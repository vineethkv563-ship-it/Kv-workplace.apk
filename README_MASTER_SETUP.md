# KV Workplace — Staff Management, Shift Attendance, Floor-Wise Complaint & Movement Monitoring System

## Architecture Overview

1. **Android Mobile Application (`/app`)** — Kotlin + Jetpack Compose + Material 3 + Room v5 + WorkManager + Hardware-backed Keystore (`SecureVault`).
   - **Staff & Supervisor App**: Admin-provided Employee ID + Registered Mobile Number + 6-digit OTP login, separate two-step OTP Application Logout (preserving active shifts), 9-hour Shift Logout enforcement + Admin Emergency Shift Unlock, 4-step dynamic Complaint Reporting (`CMP-xxxx`), strict floor-wise complaint isolation, atomic `WORK IN PROGRESS` claim locking, 5-min start & 15-min completion SLA monitoring, mandatory camera completion photos, dedicated read-only **FLOOR STAFF DETAILS**, **STAFF MOVEMENT ALERTS**, and audible push notifications with deep links.
   - **Controlled BYOD Work Launcher (`WorkLauncherActivity`)**: Permanent default home launcher with approved work apps allowlist and atomic shift logout.
2. **Central Backend (`/backend`)** — NestJS + PostgreSQL (`pg` parameterized queries) + `scrypt` salted password hashing + HMAC-SHA256 OTP challenges + 15-second independent SLA & Movement Alert background monitor + Twilio/Webhook SMS + FCM audible push dispatch + magic-byte validated confined photo storage.
3. **Backend Command Web Portal (`/admin-dashboard`)** — Production Next.js 15 + React 19 + Tailwind CSS web application supporting **two operational modes**:
   - **Live Cloud Sync Mode (Google Sign-In, zero server required)**: Connects directly via Firebase Web SDK to the exact same centralized Firestore database (`ai-studio-android-kvworkpl-9e587ff8-d3bd-42df-a9d4-41ee5337cbf9`) used by all Android phones. Provides real-time CRUD for Supervisors & Official Shift Mobiles, Company-Isolated Duty/Festival Mode & Theme, Campus Geofence, Searchable Staff Directory (+ CSV export), and Multi-Company Workspace & Admin Role Management.
   - **Central SQL Server Mode (Admin ID + Password)**: Connects to the self-hosted NestJS + PostgreSQL backend (`/backend`) for full enterprise modules (Overview KPIs + floor charts + CSV exports, Master Staff Excel import, Dynamic Floors/Areas/Locations, Floor Assignments, Active Shifts & Emergency Unlocks, Complaints & SLA, Movement Alerts, AI Assistant).
4. **PostgreSQL Migrations (`/database/migrations`)**:
   - `004_master_staff_complaint_movement_system.sql` provisions all master tables, indexes, and initial dynamic Floor -> Area -> Location defaults (Ground Floor through 7th Floor).

## Quick Start: Live Firebase Cloud Backend Website (Syncs with Android Phones)

1. Copy `/admin-dashboard/.env.example` to `/admin-dashboard/.env.local`.
2. In Firebase Console (`gen-lang-client-0666566703`) → **Project Settings → Your apps → Add Web App**, copy `apiKey` and `appId` into `NEXT_PUBLIC_FIREBASE_API_KEY` and `NEXT_PUBLIC_FIREBASE_APP_ID` inside `admin-dashboard/.env.local`.
3. Ensure your web hosting domain (and `localhost` for local testing) is listed under **Firebase Console → Authentication → Settings → Authorized domains**.
4. Install and start the backend website:

```bash
cd admin-dashboard && npm install && npm run build && npm run start
```

Open `http://localhost:3000`, click **Sign In with Google**, and sign in with the Super Admin Google account (or an authorized Company Admin account). Any edits to Supervisors, Shift Mobiles, Themes, Geofences, or Staff Directory appear immediately on all synced Android devices.

## Required Server Environment Variables (Optional Self-Hosted PostgreSQL Mode)

Copy `/backend/.env.example` to `/backend/.env` on your server and configure:
- `DATABASE_URL` — PostgreSQL connection string
- `JWT_SECRET` — Strong 32+ byte random secret for signing Admin/Staff Bearer tokens
- `OTP_SECRET` — Strong secret for HMAC-SHA256 OTP digests
- `ADMIN_BOOTSTRAP_ID` / `ADMIN_BOOTSTRAP_PASSWORD` — Initial Admin credentials (hashed with `scrypt` on bootstrap)
- `CORS_ALLOWED_ORIGINS` — Comma-separated allowlist for the Admin Web Portal origin
- `SMS_PROVIDER` (`webhook` or `twilio`) + provider credentials for live OTP SMS delivery
- `FCM_SERVICE_ACCOUNT_JSON` (or `FCM_SERVER_KEY`) for live Android push notifications with sound

> Never commit `.env` or `.env.local` files or secrets to version control.

## Running Self-Hosted NestJS Backend & Admin Web Portal (`v1.2.0`)

```bash
# 1. Verify and apply all 15 ordered PostgreSQL migrations (000 through 013)
node database/migrate.js --verify-only
DATABASE_URL="postgres://<user>:<pass>@<host>:5432/kv_workplace?sslmode=require" node database/migrate.js

# 2. Build, test, and start Central NestJS Backend (default port 4000)
npm --prefix backend ci
npm --prefix backend run build
npm --prefix backend test
npm --prefix backend run start

# 3. Typecheck, build, and start Admin Web Portal (default port 3000)
npm --prefix admin-dashboard ci
npm --prefix admin-dashboard run typecheck
NODE_ENV=production NEXT_PUBLIC_API_URL=https://api.yourcompany.com npm --prefix admin-dashboard run build
npm --prefix admin-dashboard run start
```

## Key Central Backend Endpoints

- **Auth & Sessions**: `POST /api/v1/auth/otp/request`, `POST /api/v1/auth/otp/verify`, `POST /api/v1/auth/logout/otp/request`, `POST /api/v1/auth/logout/otp/verify`, `POST /api/v1/auth/logout`, `POST /api/v1/auth/refresh`, `POST /api/v1/auth/admin/login`, `GET /api/v1/time`
- **Shifts & 9-Hour Lock**: `POST /api/v1/shifts/login`, `POST /api/v1/shifts/logout`, `GET /api/v1/shifts/current`, `POST /api/v1/admin/shifts/:shiftId/emergency-unlock`, `GET /api/v1/admin/emergency-unlocks`
- **Dynamic Floors / Areas / Locations / Categories**: `GET/POST/PATCH /api/v1/config/floors`, `/areas`, `/locations`, `/categories`
- **Floor Staff Details & Admin Assignment**: `GET /api/v1/supervisor/floor-staff` (tenant-scoped with per-floor active headcount summaries), `GET/POST /api/v1/admin/floor-assignments`, `GET /api/v1/admin/assignment-history`
- **Floor-Wise Complaints & SLA**: `POST /api/v1/complaints`, `GET /api/v1/complaints`, `POST /api/v1/complaints/:id/claim`, `POST /api/v1/complaints/:id/complete`, `PATCH /api/v1/admin/complaints/:id`, `GET /api/v1/complaints/:id/history`
- **Authenticated Uploads**: `GET /api/v1/uploads/:fileName` (enforces `upload_file_registry` company isolation for inspection photos and public logo delivery)
- **Movement Monitoring**: `GET/PUT /api/v1/admin/movement/settings`, `POST /api/v1/movement/heartbeat`, `GET /api/v1/movement/alerts`, `POST /api/v1/movement/alerts/:id/action`
- **Admin Dashboard**: `GET /api/v1/admin/dashboard/summary`

## Automated Verification Suites

```bash
# 1. Android JVM unit & security tests
gradle :app:testDebugUnitTest

# 2. Backend NestJS build & security tests (7/7)
npm --prefix backend run build && npm --prefix backend test

# 3. Firestore rules emulator tests (13/13)
firebase emulators:exec --only firestore "node --test firestore.test.js"

# 4. Admin Dashboard typecheck & production build
npm --prefix admin-dashboard run typecheck && NODE_ENV=production npm --prefix admin-dashboard run build

# 5. Deterministic migration manifest check (15 ordered SQL files)
node database/migrate.js --verify-only
```

## Documentation & Production Readiness

- **Final Production Readiness Report:** `docs/FINAL_PRODUCTION_READINESS_REPORT.md`
- **Deployment & Operations Guide:** `docs/DEPLOYMENT_AND_OPERATIONS_GUIDE.md`
- **Commercial, Legal & User Manuals (19 Documents):** `docs/business-and-customer/`
- **Automated Backup Script:** `database/backup_and_verify.sh`
