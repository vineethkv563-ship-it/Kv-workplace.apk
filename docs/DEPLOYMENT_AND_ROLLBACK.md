# KV Workplace — Maintainable Deployment, Version Management & Rollback Procedure

## 1. Component Separation
- **Mobile Application (`/app`)**: Kotlin + Jetpack Compose Android APK/AAB distributed via Google Play (or managed enterprise store). Never embeds server secrets or displays technical API endpoints to Staff/Supervisors.
- **Central Backend API (`/backend`)**: Independent NestJS service (`PORT=4000`). Version controlled via `BACKEND_API_VERSION`.
- **Admin Web Portal (`/admin-dashboard`)**: Independent Next.js 15 web application (`PORT=3000`). Version controlled via `ADMIN_PORTAL_VERSION`.
- **PostgreSQL Database (`/database/migrations`)**: Additive, ordered SQL migrations (`004`, `005`, ...). Never drops or overwrites existing staff, shift, complaint, assignment, or audit tables.

## 2. Environment Separation
Maintain distinct environment files outside Git:
- `development`: `/backend/.env.development` & `/admin-dashboard/.env.development`
- `staging`: `/backend/.env.staging` & `/admin-dashboard/.env.staging`
- `production`: `/backend/.env.production` & `/admin-dashboard/.env.production`

Never commit real `.env` files, database URLs, JWT secrets, OTP keys, or FCM credentials to source control.

## 3. Zero-Data-Loss Backend Deployment Procedure
1. **Validate Build & Tests**:
   ```bash
   cd backend && npm ci && npm run build
   ```
2. **Backup Production PostgreSQL Database BEFORE Migrations**:
   ```bash
   pg_dump "$DATABASE_URL" -Fc -f "backup_$(date +%Y%m%d_%H%M%S).dump"
   ```
3. **Apply Additive Migrations Only**:
   ```bash
   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -f database/migrations/005_app_updates_version_management.sql
   ```
4. **Deploy New Backend Release** (tagging previous stable Docker image / Git tag):
   ```bash
   BACKEND_API_VERSION=1.1.0 npm run start:prod
   ```
5. **Post-Deployment Verification Checklist**:
   - `GET /api/v1/health` returns `200 OK`
   - Admin Login (`POST /api/v1/auth/admin/login`) succeeds
   - Protected `GET /api/v1/admin/system-info` reports `databaseHealth: CONNECTED`
   - Staff OTP login, Shift Login, 4-step Complaint reporting, and Push Notifications verified
   - Record deployment via Admin Web Portal -> **System Info & API** (or `POST /api/v1/admin/deployments`)

## 4. Independent Admin Web Portal Deployment Procedure
1. Build and start `/admin-dashboard` independently without restarting PostgreSQL or Mobile clients:
   ```bash
   cd admin-dashboard && npm ci && NEXT_PUBLIC_API_URL="https://api.yourcompany.com" npm run build && npm run start
   ```
2. Record the new Admin Web Portal version in **System Info & API -> System Version**.

## 5. Mobile App Update Publishing Procedure
1. Build and sign a new Android AAB/APK with incremented `versionCode` and `versionName` in `app/build.gradle.kts` (e.g. `1.2.0`).
2. Upload and roll out the signed binary on **Google Play Console** (or managed enterprise EMM store).
3. In the Admin Web Portal -> **App Version & Updates**, create version `1.2.0` with categorized release notes (New Features, Bug Fixes, Performance Improvements, Security Updates), choose **Optional** or **Mandatory**, set `minSupportedVersion`, and click **Publish**.
4. Mobile clients automatically check `/api/v1/app/version-check` on launch and every 6 hours, showing update notifications **only** when a newer release is published.

## 6. Controlled Rollback Procedure
If any deployment health check fails:
1. Revert the running service to the previous stable Git tag / container image (e.g. `v1.0.0`).
2. Record the rollback via `POST /api/v1/admin/deployments/:id/rollback` (or click **Rollback** in Admin Web Portal -> **System Info & API**).
3. Because database migrations are strictly additive, existing staff accounts, active shifts, complaints, floor assignments, and audit logs remain 100% intact. Restore a `pg_dump` backup only through a controlled maintenance recovery window if data corruption occurred.
