import { Injectable, OnModuleDestroy, OnModuleInit } from '@nestjs/common';
import { Pool } from 'pg';
import { dispatchFcmPush } from './security.util';

/**
 * Independent Server-Side Background Monitor for:
 *  1. 5-Minute Complaint Work-Start SLA -> marks START_TIME_OVERDUE (never auto-starts)
 *  2. 15-Minute Complaint Completion SLA -> marks COMPLETION_TIME_OVERDUE (never auto-closes)
 *  3. 15-Minute Staff Inactivity Movement Alerts -> single alert per incident when reliable data confirms stillness
 *
 * Runs continuously on the server even when all mobile applications are closed or offline.
 */
@Injectable()
export class SlaAndMovementMonitorService implements OnModuleInit, OnModuleDestroy {
  private readonly pool = new Pool({ connectionString: process.env.DATABASE_URL });
  private timer: NodeJS.Timeout | null = null;
  private isTicking = false;

  onModuleInit() {
    this.timer = setInterval(() => {
      void this.runMonitoringCycle();
    }, 15_000);
  }

  onModuleDestroy() {
    if (this.timer) {
      clearInterval(this.timer);
      this.timer = null;
    }
  }

  async runMonitoringCycle(): Promise<void> {
    if (this.isTicking || !process.env.DATABASE_URL) return;
    this.isTicking = true;
    try {
      await this.checkStartTimeOverdueComplaints();
      await this.checkCompletionTimeOverdueComplaints();
      await this.checkMovementInactivityAlerts();
    } catch {
      // Keep background monitor resilient across transient DB restarts
    } finally {
      this.isTicking = false;
    }
  }

  private async notifyUsers(
    recipientIds: string[],
    recipientRole: string,
    title: string,
    body: string,
    meta: { complaintId?: string; movementAlertId?: string },
  ): Promise<void> {
    if (recipientIds.length === 0) return;
    for (const recipientId of recipientIds) {
      await this.pool.query(
        `INSERT INTO notifications (recipient_id, recipient_role, complaint_id, movement_alert_id, title, body, sound_enabled, delivery_status)
         VALUES ($1, $2, $3, $4, $5, $6, TRUE, 'SENT')`,
        [recipientId, recipientRole, meta.complaintId ?? null, meta.movementAlertId ?? null, title, body],
      );
    }
    const tokenRes = await this.pool.query(
      `SELECT push_token FROM device_tokens WHERE employee_id = ANY($1::uuid[]) AND is_valid = TRUE`,
      [recipientIds],
    );
    const tokens = tokenRes.rows.map((r) => String(r.push_token));
    if (tokens.length > 0) {
      const { invalidTokens } = await dispatchFcmPush(tokens, title, body, {
        complaintId: meta.complaintId || '',
        movementAlertId: meta.movementAlertId || '',
      });
      if (invalidTokens.length > 0) {
        await this.pool.query(
          `UPDATE device_tokens SET is_valid = FALSE WHERE push_token = ANY($1::text[])`,
          [invalidTokens],
        );
      }
    }
  }

  private async checkStartTimeOverdueComplaints(): Promise<void> {
    const { rows } = await this.pool.query(
      `UPDATE complaints
          SET status = 'START_TIME_OVERDUE',
              start_overdue_notified = TRUE,
              updated_at = NOW()
        WHERE status IN ('SUBMITTED', 'PENDING', 'ASSIGNED')
          AND work_started_at IS NULL
          AND start_overdue_notified = FALSE
          AND NOW() > start_deadline_at
      RETURNING *`,
    );

    if (rows.length === 0) return;

    for (const c of rows) {
      const adminsRes = await this.pool.query(
        `SELECT id FROM employees
          WHERE role = 'ADMIN'
            AND is_active = TRUE
            AND ($1::text IS NULL OR company_id = $1 OR is_super_admin = TRUE)`,
        [c.company_id || null],
      );
      const adminIds = adminsRes.rows.map((r) => String(r.id));

      await this.pool.query(
        `INSERT INTO complaint_history (complaint_id, complaint_code, event_type, user_code, user_name, details)
         VALUES ($1, $2, 'START_TIME_OVERDUE', 'SYSTEM', 'SLA Monitor', 'No staff started work within 5-minute deadline.')`,
        [c.id, c.complaint_code],
      );

      const title = `START TIME OVERDUE • ${c.complaint_code}`;
      const body = `${c.floor_name} – ${c.location_name} ${c.area_name} (${c.category}): Work did not start within 5 minutes.`;
      await this.notifyUsers([String(c.reported_by_id)], 'SUPERVISOR', title, body, {
        complaintId: String(c.id),
      });
      await this.notifyUsers(adminIds, 'ADMIN', title, body, { complaintId: String(c.id) });
    }
  }

  private async checkCompletionTimeOverdueComplaints(): Promise<void> {
    const { rows } = await this.pool.query(
      `UPDATE complaints
          SET status = 'COMPLETION_TIME_OVERDUE',
              completion_overdue_notified = TRUE,
              updated_at = NOW()
        WHERE status = 'IN_PROGRESS'
          AND completed_at IS NULL
          AND completion_deadline_at IS NOT NULL
          AND completion_overdue_notified = FALSE
          AND NOW() > completion_deadline_at
      RETURNING *`,
    );

    if (rows.length === 0) return;

    for (const c of rows) {
      const adminsRes = await this.pool.query(
        `SELECT id FROM employees
          WHERE role = 'ADMIN'
            AND is_active = TRUE
            AND ($1::text IS NULL OR company_id = $1 OR is_super_admin = TRUE)`,
        [c.company_id || null],
      );
      const adminIds = adminsRes.rows.map((r) => String(r.id));

      await this.pool.query(
        `INSERT INTO complaint_history (complaint_id, complaint_code, event_type, user_code, user_name, details)
         VALUES ($1, $2, 'COMPLETION_TIME_OVERDUE', 'SYSTEM', 'SLA Monitor', 'Work exceeded 15-minute completion deadline. Complaint remains open until completed with photo.')`,
        [c.id, c.complaint_code],
      );

      const title = `COMPLETION OVERDUE • ${c.complaint_code}`;
      const body = `${c.floor_name} – ${c.location_name} ${c.area_name} handled by ${c.assigned_staff_name || c.assigned_staff_code || 'Staff'} exceeded 15-minute completion target.`;
      await this.notifyUsers([String(c.reported_by_id)], 'SUPERVISOR', title, body, {
        complaintId: String(c.id),
      });
      await this.notifyUsers(adminIds, 'ADMIN', title, body, { complaintId: String(c.id) });
    }
  }

  private async checkMovementInactivityAlerts(): Promise<void> {
    const settingsRes = await this.pool.query(
      `SELECT * FROM movement_monitoring_settings WHERE id = 'default' LIMIT 1`,
    );
    const settings = settingsRes.rows[0];
    if (!settings || !settings.is_enabled) return;

    const currentHour = new Date().getUTCHours();
    const inWorkingHours =
      settings.monitoring_start_hour <= settings.monitoring_end_hour
        ? currentHour >= settings.monitoring_start_hour && currentHour <= settings.monitoring_end_hour
        : currentHour >= settings.monitoring_start_hour || currentHour <= settings.monitoring_end_hour;
    if (!inWorkingHours) return;

    const thresholdMinutes = Number(settings.inactivity_threshold_minutes || 15);
    const disabledFloors: string[] = settings.disabled_floors || [];
    const disabledStaff: string[] = settings.disabled_staff_codes || [];

    const candidatesRes = await this.pool.query(
      `SELECT DISTINCT ON (s.id)
              s.id AS shift_id,
              s.employee_id,
              s.employee_code,
              s.employee_name,
              s.floor_name,
              s.area_name,
              e.company_id,
              e.movement_monitoring_enabled,
              me.last_movement_at,
              me.data_availability,
              EXTRACT(EPOCH FROM (NOW() - me.last_movement_at)) / 60.0 AS stationary_minutes
         FROM shifts s
         JOIN employees e ON e.id = s.employee_id
         JOIN movement_events me ON me.shift_id = s.id
        WHERE s.status = 'ACTIVE'
          AND e.is_active = TRUE
          AND e.movement_monitoring_enabled = TRUE
        ORDER BY s.id, me.recorded_at DESC`,
    );

    if (candidatesRes.rows.length === 0) return;

    const disabledFloorSet = new Set(disabledFloors.map((f) => String(f).toUpperCase()));
    const disabledStaffSet = new Set(disabledStaff.map((c) => String(c).toUpperCase()));

    for (const row of candidatesRes.rows) {
      if (row.data_availability !== 'AVAILABLE') continue;
      if (disabledFloorSet.has(String(row.floor_name || '').toUpperCase())) continue;
      if (disabledStaffSet.has(String(row.employee_code || '').toUpperCase())) continue;
      const stationaryMins = Math.floor(Number(row.stationary_minutes || 0));
      if (stationaryMins < thresholdMinutes) continue;

      const existingRes = await this.pool.query(
        `SELECT id FROM movement_alerts
          WHERE shift_id = $1
            AND status IN ('MOVEMENT_ALERT', 'ACKNOWLEDGED', 'CHECKED', 'ESCALATED')
            AND last_movement_at = $2
          LIMIT 1`,
        [row.shift_id, row.last_movement_at],
      );
      if (existingRes.rows.length > 0) continue;

      const supervisorsRes = await this.pool.query(
        `SELECT id, employee_code FROM employees
          WHERE role IN ('SUPERVISOR', 'ADMIN')
            AND is_active = TRUE
            AND ($1::text IS NULL OR company_id = $1 OR is_super_admin = TRUE)`,
        [row.company_id || null],
      );
      const supervisorIds = supervisorsRes.rows.map((r) => String(r.id));
      const primarySupCode = supervisorsRes.rows[0]?.employee_code || 'SUP-101';

      const alertCode = `MOV-${Date.now().toString(36).toUpperCase().slice(-5)}${Math.floor(10 + Math.random() * 90)}`;
      const inserted = await this.pool.query(
        `INSERT INTO movement_alerts
          (alert_code, company_id, shift_id, employee_id, employee_code, employee_name, floor_name, area_name,
           last_movement_at, inactivity_minutes, data_availability, status, supervisor_notified_code)
         VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,'AVAILABLE','MOVEMENT_ALERT',$11)
         RETURNING *`,
        [
          alertCode,
          row.company_id || null,
          row.shift_id,
          row.employee_id,
          row.employee_code,
          row.employee_name,
          row.floor_name,
          row.area_name || 'Assigned Area',
          row.last_movement_at,
          stationaryMins,
          primarySupCode,
        ],
      );
      const alert = inserted.rows[0];
      await this.pool.query(
        `INSERT INTO movement_alert_history (alert_id, event_type, actor_code, actor_name, details)
         VALUES ($1, 'ALERT_CREATED', 'SYSTEM', 'Movement Monitor', $2)`,
        [
          alert.id,
          `Device telemetry reported no movement for ${stationaryMins} minutes on ${row.floor_name} (${row.area_name || 'Assigned Area'}). Pending supervisor check-in.`,
        ],
      );

      const title = `TELEMETRY INACTIVITY CHECK • ${row.employee_name} (${row.employee_code})`;
      const body = `${row.floor_name} – ${row.area_name || 'Area'}: Device telemetry inactive for ${stationaryMins} min. Pending Supervisor Check-In.`;
      await this.notifyUsers(supervisorIds, 'SUPERVISOR', title, body, {
        movementAlertId: String(alert.id),
      });
    }
  }
}
