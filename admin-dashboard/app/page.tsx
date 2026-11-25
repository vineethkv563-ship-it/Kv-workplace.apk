'use client';

import React, { useEffect, useMemo, useState } from 'react';

interface EmployeeRecord {
  id: string;
  employee_code: string;
  full_name: string;
  department: string;
  shift_name: string;
  shift_start_hour?: number;
  shift_start_minute?: number;
  shift_end_hour?: number;
  shift_end_minute?: number;
  is_active: boolean;
}

interface AttendanceRecord {
  id: string;
  employee_id?: string;
  employee_code: string;
  date_key: string;
  clock_in_at?: string;
  clock_out_at?: string | null;
  status: string;
  site_name: string;
  within_geofence: boolean;
  break_minutes: number;
}

interface ZoneRecord {
  id: string;
  qr_code: string;
  building: string;
  floor_name: string;
  wing: string;
  area_type: string;
  area_name: string;
}

interface AssignmentRecord {
  id: string;
  zone_id: string;
  qr_code: string;
  building: string;
  floor_name: string;
  wing: string;
  area_name: string;
  employee_id: string;
  employee_code: string;
  employee_name: string;
  schedule_type: string;
  shift_name: string;
  assignment_status: string;
  previous_employee_code?: string | null;
  is_active: boolean;
}

interface QrScanRecord {
  id: string;
  employee_id: string;
  employee_code: string;
  employee_name: string;
  zone_id: string;
  qr_code: string;
  building: string;
  floor_name: string;
  wing: string;
  area_name: string;
  scan_type: string;
  is_authorized: boolean;
  warning_message?: string;
  date_key: string;
  scanned_at: string;
  check_out_at?: string | null;
  verified_by_supervisor_code?: string | null;
}

interface ComplaintRecord {
  id: string;
  ticket_code: string;
  qr_code: string;
  building: string;
  floor_name: string;
  wing: string;
  area_name: string;
  category: string;
  description: string;
  priority: string;
  status: string;
  reported_by_name: string;
  assigned_employee_code?: string | null;
  assigned_employee_name?: string | null;
  reported_at: string;
  due_at: string;
  verified_at?: string | null;
  rejection_remarks?: string;
}

interface OverviewPayload {
  employees: EmployeeRecord[];
  attendance: AttendanceRecord[];
  devices: Array<{
    id: string;
    device_model: string;
    android_version: string;
    is_work_profile: boolean;
    compliance_status: string;
  }>;
  calls: Array<{
    id: string;
    direction: string;
    category: string;
    duration_seconds: number;
  }>;
}

interface HousekeepingPayload {
  zones: ZoneRecord[];
  assignments: AssignmentRecord[];
  scans: QrScanRecord[];
  complaints: ComplaintRecord[];
}

const API_URL = process.env.NEXT_PUBLIC_API_URL || 'http://localhost:4000';

function formatShiftTime(hour: number, minute: number): string {
  return `${String(hour).padStart(2, '0')}:${String(minute).padStart(2, '0')}`;
}

function resolveShiftWindow(employee?: EmployeeRecord): {
  startMin: number;
  endMin: number;
  label: string;
} | null {
  if (!employee) return null;
  if (
    typeof employee.shift_start_hour === 'number' &&
    typeof employee.shift_end_hour === 'number'
  ) {
    const startMin = employee.shift_start_hour * 60 + (employee.shift_start_minute ?? 0);
    const endMin = employee.shift_end_hour * 60 + (employee.shift_end_minute ?? 0);
    const label = `${formatShiftTime(employee.shift_start_hour, employee.shift_start_minute ?? 0)}–${formatShiftTime(employee.shift_end_hour, employee.shift_end_minute ?? 0)}`;
    return { startMin, endMin, label };
  }
  const match = employee.shift_name?.match(/(\d{1,2}):(\d{2})\s*[–-]\s*(\d{1,2}):(\d{2})/);
  if (match) {
    const sh = Number(match[1]);
    const sm = Number(match[2]);
    const eh = Number(match[3]);
    const em = Number(match[4]);
    return {
      startMin: sh * 60 + sm,
      endMin: eh * 60 + em,
      label: `${formatShiftTime(sh, sm)}–${formatShiftTime(eh, em)}`,
    };
  }
  return null;
}

function evaluateAssignedShiftStatus(
  row: AttendanceRecord,
  employee: EmployeeRecord | undefined,
  now: Date,
): { label: string; windowLabel: string; badgeClass: string; showPulse: boolean } {
  const windowInfo = resolveShiftWindow(employee);
  const windowLabel = windowInfo?.label ?? employee?.shift_name ?? 'Unassigned';
  const nowMinutes = now.getHours() * 60 + now.getMinutes();

  const isWithinAssignedWindow = windowInfo
    ? windowInfo.startMin <= windowInfo.endMin
      ? nowMinutes >= windowInfo.startMin && nowMinutes < windowInfo.endMin
      : nowMinutes >= windowInfo.startMin || nowMinutes < windowInfo.endMin
    : false;

  const isActiveNow =
    (row.status === 'ACTIVE' || row.status === 'ON_BREAK') && !row.clock_out_at;

  if (isActiveNow && row.status === 'ACTIVE' && isWithinAssignedWindow) {
    return {
      label: 'Working Assigned Shift',
      windowLabel,
      badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200',
      showPulse: true,
    };
  }
  if (isActiveNow && row.status === 'ON_BREAK' && isWithinAssignedWindow) {
    return {
      label: 'On Break (In Shift)',
      windowLabel,
      badgeClass: 'bg-amber-50 text-amber-700 border-amber-200',
      showPulse: false,
    };
  }
  if (isActiveNow && !isWithinAssignedWindow) {
    return {
      label: 'Working Off-Shift',
      windowLabel,
      badgeClass: 'bg-indigo-50 text-indigo-700 border-indigo-200',
      showPulse: true,
    };
  }
  if (isWithinAssignedWindow) {
    return {
      label: 'Clocked Out (In Shift)',
      windowLabel,
      badgeClass: 'bg-rose-50 text-rose-700 border-rose-200',
      showPulse: false,
    };
  }
  return {
    label: 'Off Shift',
    windowLabel,
    badgeClass: 'bg-slate-100 text-slate-600 border-slate-200',
    showPulse: false,
  };
}

export default function OfficeOsAdminDashboardPage() {
  const [username, setUsername] = useState('admin');
  const [password, setPassword] = useState('');
  const [token, setToken] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [activeTab, setActiveTab] = useState<'WORKFORCE' | 'HOUSEKEEPING'>('HOUSEKEEPING');
  const [overview, setOverview] = useState<OverviewPayload | null>(null);
  const [hkData, setHkData] = useState<HousekeepingPayload | null>(null);
  const [now, setNow] = useState<Date>(() => new Date());

  // Housekeeping filters
  const [buildingFilter, setBuildingFilter] = useState('ALL');
  const [floorFilter, setFloorFilter] = useState('ALL');
  const [wingFilter, setWingFilter] = useState('ALL');
  const [employeeQuery, setEmployeeQuery] = useState('');

  // Quick Assign Form state
  const [assignZoneId, setAssignZoneId] = useState('');
  const [assignEmployeeId, setAssignEmployeeId] = useState('');
  const [assignSchedule, setAssignSchedule] = useState('DAILY');

  useEffect(() => {
    const timer = setInterval(() => setNow(new Date()), 30_000);
    return () => clearInterval(timer);
  }, []);

  async function refreshAll(authToken: string) {
    const [overviewRes, hkRes] = await Promise.all([
      fetch(`${API_URL}/api/v1/admin/overview`, {
        headers: { Authorization: `Bearer ${authToken}` },
      }),
      fetch(`${API_URL}/api/v1/housekeeping/overview`, {
        headers: { Authorization: `Bearer ${authToken}` },
      }),
    ]);
    if (overviewRes.ok) {
      const ov = (await overviewRes.json()) as OverviewPayload;
      setOverview(ov);
      if (!assignEmployeeId && ov.employees.length > 0) setAssignEmployeeId(ov.employees[0].id);
    }
    if (hkRes.ok) {
      const hk = (await hkRes.json()) as HousekeepingPayload;
      setHkData(hk);
      if (!assignZoneId && hk.zones.length > 0) setAssignZoneId(hk.zones[0].id);
    }
  }

  async function handleLogin(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    const res = await fetch(`${API_URL}/api/v1/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ identifier: username, password, portal: 'ADMIN' }),
    });
    if (!res.ok) {
      setError('Invalid administrator credentials or API offline.');
      return;
    }
    const data = await res.json();
    setToken(data.accessToken);
    await refreshAll(data.accessToken);
  }

  async function handleAssignSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!token || !assignZoneId || !assignEmployeeId) return;
    const res = await fetch(`${API_URL}/api/v1/housekeeping/assignments`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${token}`,
      },
      body: JSON.stringify({
        zoneId: assignZoneId,
        employeeId: assignEmployeeId,
        scheduleType: assignSchedule,
      }),
    });
    if (res.ok) {
      await refreshAll(token);
    }
  }

  async function downloadExcel() {
    if (!token) return;
    const res = await fetch(`${API_URL}/api/v1/reports/excel`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'KVWorkplace_Housekeeping_Report.xlsx';
    a.click();
    URL.revokeObjectURL(url);
  }

  const todayKey = now.toISOString().slice(0, 10);

  const buildings = useMemo(
    () => ['ALL', ...Array.from(new Set((hkData?.zones ?? []).map((z) => z.building)))],
    [hkData?.zones],
  );
  const floors = useMemo(
    () => ['ALL', ...Array.from(new Set((hkData?.zones ?? []).map((z) => z.floor_name)))],
    [hkData?.zones],
  );
  const wings = useMemo(
    () => ['ALL', ...Array.from(new Set((hkData?.zones ?? []).map((z) => z.wing)))],
    [hkData?.zones],
  );

  const activeAssignments = useMemo(() => {
    return (hkData?.assignments ?? []).filter((a) => {
      if (!a.is_active) return false;
      if (buildingFilter !== 'ALL' && a.building !== buildingFilter) return false;
      if (floorFilter !== 'ALL' && a.floor_name !== floorFilter) return false;
      if (wingFilter !== 'ALL' && a.wing !== wingFilter) return false;
      if (
        employeeQuery.trim() &&
        !`${a.employee_code} ${a.employee_name} ${a.area_name}`
          .toLowerCase()
          .includes(employeeQuery.toLowerCase())
      ) {
        return false;
      }
      return true;
    });
  }, [hkData?.assignments, buildingFilter, floorFilter, wingFilter, employeeQuery]);

  const filteredComplaints = useMemo(() => {
    return (hkData?.complaints ?? []).filter((c) => {
      if (buildingFilter !== 'ALL' && c.building !== buildingFilter) return false;
      if (floorFilter !== 'ALL' && c.floor_name !== floorFilter) return false;
      if (wingFilter !== 'ALL' && c.wing !== wingFilter) return false;
      if (
        employeeQuery.trim() &&
        !`${c.ticket_code} ${c.assigned_employee_code ?? ''} ${c.area_name} ${c.category}`
          .toLowerCase()
          .includes(employeeQuery.toLowerCase())
      ) {
        return false;
      }
      return true;
    });
  }, [hkData?.complaints, buildingFilter, floorFilter, wingFilter, employeeQuery]);

  const todayScans = useMemo(
    () => (hkData?.scans ?? []).filter((s) => s.date_key === todayKey && s.is_authorized),
    [hkData?.scans, todayKey],
  );

  const checkedInEmpSet = useMemo(
    () => new Set(todayScans.map((s) => s.employee_id)),
    [todayScans],
  );

  const assignedEmpIds = useMemo(
    () => Array.from(new Set(activeAssignments.map((a) => a.employee_id))),
    [activeAssignments],
  );

  if (!token) {
    return (
      <main className="min-h-screen bg-slate-950 text-slate-100 flex items-center justify-center p-6">
        <form
          onSubmit={handleLogin}
          className="w-full max-w-md bg-slate-900 border border-slate-800 rounded-2xl p-8 space-y-5"
        >
          <div>
            <p className="text-xs font-mono tracking-widest text-blue-400">KV WORKPLACE</p>
            <h1 className="text-2xl font-bold mt-1">Admin Web Dashboard</h1>
            <p className="text-sm text-slate-400 mt-1">
              Sign in with separate administrator credentials.
            </p>
          </div>
          <input
            className="w-full rounded-xl bg-slate-950 border border-slate-700 px-4 py-3 text-sm"
            placeholder="Admin Username"
            value={username}
            onChange={(e) => setUsername(e.target.value)}
          />
          <input
            type="password"
            className="w-full rounded-xl bg-slate-950 border border-slate-700 px-4 py-3 text-sm"
            placeholder="Administrator Password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
          {error && <p className="text-sm text-red-400">{error}</p>}
          <button
            type="submit"
            className="w-full rounded-xl bg-blue-600 hover:bg-blue-500 py-3 font-semibold text-sm"
          >
            Authenticate Admin Session
          </button>
        </form>
      </main>
    );
  }

  return (
    <main className="min-h-screen bg-slate-50 text-slate-900 p-8">
      <header className="max-w-7xl mx-auto flex flex-wrap items-center justify-between gap-4 pb-6 border-b border-slate-200">
        <div>
          <p className="text-xs font-mono tracking-widest text-blue-700">KV WORKPLACE • ENTERPRISE</p>
          <h1 className="text-2xl font-bold">Workforce & Housekeeping Operations Dashboard</h1>
        </div>
        <div className="flex flex-wrap gap-3">
          <button
            onClick={() => setActiveTab('HOUSEKEEPING')}
            className={`rounded-xl px-4 py-2.5 text-sm font-semibold ${
              activeTab === 'HOUSEKEEPING' ? 'bg-blue-600 text-white' : 'bg-white border border-slate-300'
            }`}
          >
            Housekeeping Live Monitor
          </button>
          <button
            onClick={() => setActiveTab('WORKFORCE')}
            className={`rounded-xl px-4 py-2.5 text-sm font-semibold ${
              activeTab === 'WORKFORCE' ? 'bg-blue-600 text-white' : 'bg-white border border-slate-300'
            }`}
          >
            Attendance & Shifts
          </button>
          <button
            onClick={downloadExcel}
            className="rounded-xl bg-emerald-600 text-white px-4 py-2.5 text-sm font-semibold"
          >
            Export Excel (.xlsx)
          </button>
          <button
            onClick={() => {
              setToken(null);
              setOverview(null);
              setHkData(null);
            }}
            className="rounded-xl border border-slate-300 px-4 py-2.5 text-sm font-semibold"
          >
            Sign Out
          </button>
        </div>
      </header>

      {activeTab === 'HOUSEKEEPING' ? (
        <div className="max-w-7xl mx-auto mt-6 space-y-6">
          {/* Multi-criteria Filter Bar */}
          <section className="bg-white rounded-2xl border border-slate-200 p-4 flex flex-wrap gap-3 items-center">
            <select
              className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
              value={buildingFilter}
              onChange={(e) => setBuildingFilter(e.target.value)}
            >
              {buildings.map((b) => (
                <option key={b} value={b}>{b === 'ALL' ? 'All Buildings' : b}</option>
              ))}
            </select>
            <select
              className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
              value={floorFilter}
              onChange={(e) => setFloorFilter(e.target.value)}
            >
              {floors.map((f) => (
                <option key={f} value={f}>{f === 'ALL' ? 'All Floors' : f}</option>
              ))}
            </select>
            <select
              className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
              value={wingFilter}
              onChange={(e) => setWingFilter(e.target.value)}
            >
              {wings.map((w) => (
                <option key={w} value={w}>{w === 'ALL' ? 'All Wings' : w}</option>
              ))}
            </select>
            <input
              className="flex-1 min-w-[200px] rounded-xl border border-slate-300 px-3 py-2 text-sm"
              placeholder="Filter by Employee ID, Name, Area, or Ticket..."
              value={employeeQuery}
              onChange={(e) => setEmployeeQuery(e.target.value)}
            />
          </section>

          {/* Floor Presence & Complaint KPI Grid */}
          <section className="grid grid-cols-2 md:grid-cols-6 gap-4">
            <div className="bg-white rounded-2xl border border-slate-200 p-4">
              <p className="text-[11px] font-mono text-slate-500">ASSIGNED STAFF</p>
              <p className="text-2xl font-bold font-mono mt-1">{assignedEmpIds.length}</p>
            </div>
            <div className="bg-white rounded-2xl border border-slate-200 p-4">
              <p className="text-[11px] font-mono text-emerald-600">CHECKED IN</p>
              <p className="text-2xl font-bold font-mono mt-1 text-emerald-700">
                {assignedEmpIds.filter((id) => checkedInEmpSet.has(id)).length}
              </p>
            </div>
            <div className="bg-white rounded-2xl border border-slate-200 p-4">
              <p className="text-[11px] font-mono text-amber-600">NOT CHECKED IN</p>
              <p className="text-2xl font-bold font-mono mt-1 text-amber-700">
                {assignedEmpIds.filter((id) => !checkedInEmpSet.has(id)).length}
              </p>
            </div>
            <div className="bg-white rounded-2xl border border-slate-200 p-4">
              <p className="text-[11px] font-mono text-slate-500">COMPLAINTS</p>
              <p className="text-2xl font-bold font-mono mt-1">{filteredComplaints.length}</p>
            </div>
            <div className="bg-white rounded-2xl border border-slate-200 p-4">
              <p className="text-[11px] font-mono text-blue-600">VERIFY PENDING</p>
              <p className="text-2xl font-bold font-mono mt-1 text-blue-700">
                {filteredComplaints.filter((c) => c.status === 'VERIFICATION_PENDING' || c.status === 'COMPLETED').length}
              </p>
            </div>
            <div className="bg-white rounded-2xl border border-slate-200 p-4">
              <p className="text-[11px] font-mono text-rose-600">OVERDUE SLA</p>
              <p className="text-2xl font-bold font-mono mt-1 text-rose-700">
                {filteredComplaints.filter((c) => c.status !== 'VERIFIED' && new Date(c.due_at).getTime() < now.getTime()).length}
              </p>
            </div>
          </section>

          {/* Floor-Wise Assignment Manager */}
          <section className="bg-white rounded-2xl border border-slate-200 p-6">
            <h2 className="text-lg font-semibold mb-3">Floor-Wise Staff Assignment & Presence</h2>
            <form onSubmit={handleAssignSubmit} className="flex flex-wrap gap-3 mb-5 pb-5 border-b border-slate-100">
              <select
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={assignZoneId}
                onChange={(e) => setAssignZoneId(e.target.value)}
              >
                {(hkData?.zones ?? []).map((z) => (
                  <option key={z.id} value={z.id}>
                    {z.floor_name} • {z.wing} • {z.area_name} ({z.qr_code})
                  </option>
                ))}
              </select>
              <select
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={assignEmployeeId}
                onChange={(e) => setAssignEmployeeId(e.target.value)}
              >
                {(overview?.employees ?? []).map((emp) => (
                  <option key={emp.id} value={emp.id}>
                    {emp.employee_code} — {emp.full_name}
                  </option>
                ))}
              </select>
              <select
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={assignSchedule}
                onChange={(e) => setAssignSchedule(e.target.value)}
              >
                <option value="DAILY">DAILY</option>
                <option value="WEEKLY">WEEKLY</option>
                <option value="SHIFT">SHIFT</option>
              </select>
              <button type="submit" className="rounded-xl bg-blue-600 text-white px-4 py-2 text-sm font-semibold">
                Assign Employee
              </button>
            </form>

            <div className="overflow-x-auto">
              <table className="w-full text-sm text-left">
                <thead className="text-xs font-mono text-slate-500 border-b">
                  <tr>
                    <th className="py-2 pr-4">Floor / Area</th>
                    <th className="py-2 pr-4">QR</th>
                    <th className="py-2 pr-4">Assigned Employee</th>
                    <th className="py-2 pr-4">Schedule</th>
                    <th className="py-2 pr-4">Presence</th>
                    <th className="py-2">Last QR Scan</th>
                  </tr>
                </thead>
                <tbody>
                  {activeAssignments.map((a) => {
                    const lastScan = todayScans.find((s) => s.employee_id === a.employee_id && s.zone_id === a.zone_id);
                    return (
                      <tr key={a.id} className="border-b last:border-0">
                        <td className="py-2.5 pr-4 font-medium">{a.floor_name} • {a.wing} • {a.area_name}</td>
                        <td className="py-2.5 pr-4 font-mono text-blue-700">{a.qr_code}</td>
                        <td className="py-2.5 pr-4">{a.employee_code} / {a.employee_name}</td>
                        <td className="py-2.5 pr-4">{a.schedule_type}</td>
                        <td className="py-2.5 pr-4">
                          <span className={`px-2.5 py-0.5 rounded-full text-xs font-medium border ${
                            lastScan ? 'bg-emerald-50 text-emerald-700 border-emerald-200' : 'bg-amber-50 text-amber-700 border-amber-200'
                          }`}>
                            {lastScan ? 'Checked In' : 'Not Checked In'}
                          </span>
                        </td>
                        <td className="py-2.5 font-mono text-xs text-slate-500">
                          {lastScan ? new Date(lastScan.scanned_at).toLocaleTimeString() : '—'}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </section>

          {/* Complaint Monitoring Table */}
          <section className="bg-white rounded-2xl border border-slate-200 p-6">
            <h2 className="text-lg font-semibold mb-4">Supervisor Complaints & Resolution Monitor</h2>
            <div className="overflow-x-auto">
              <table className="w-full text-sm text-left">
                <thead className="text-xs font-mono text-slate-500 border-b">
                  <tr>
                    <th className="py-2 pr-4">Ticket</th>
                    <th className="py-2 pr-4">Location</th>
                    <th className="py-2 pr-4">Category & Requirement</th>
                    <th className="py-2 pr-4">Priority</th>
                    <th className="py-2 pr-4">Assigned Staff</th>
                    <th className="py-2">Status</th>
                  </tr>
                </thead>
                <tbody>
                  {filteredComplaints.map((c) => {
                    const overdue = c.status !== 'VERIFIED' && new Date(c.due_at).getTime() < now.getTime();
                    return (
                      <tr key={c.id} className="border-b last:border-0">
                        <td className="py-2.5 pr-4 font-mono">{c.ticket_code}</td>
                        <td className="py-2.5 pr-4">{c.floor_name} • {c.wing} • {c.area_name}</td>
                        <td className="py-2.5 pr-4">
                          <div className="font-medium">{c.category}</div>
                          <div className="text-xs text-slate-500">{c.description}</div>
                        </td>
                        <td className="py-2.5 pr-4 font-mono text-xs">{c.priority}</td>
                        <td className="py-2.5 pr-4">{c.assigned_employee_code ?? 'Unassigned'}</td>
                        <td className="py-2.5">
                          <span className={`px-2.5 py-0.5 rounded-full text-xs font-medium border ${
                            c.status === 'VERIFIED'
                              ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                              : overdue
                                ? 'bg-rose-50 text-rose-700 border-rose-200'
                                : 'bg-blue-50 text-blue-700 border-blue-200'
                          }`}>
                            {c.status}{overdue ? ' (OVERDUE)' : ''}
                          </span>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </section>
        </div>
      ) : (
        <>
          <section className="max-w-7xl mx-auto mt-6 grid grid-cols-1 md:grid-cols-4 gap-4">
            <div className="bg-white rounded-2xl border border-slate-200 p-5">
              <p className="text-xs font-mono text-slate-500">ENROLLED STAFF</p>
              <p className="text-3xl font-bold font-mono mt-2">{overview?.employees.length ?? 0}</p>
            </div>
            <div className="bg-white rounded-2xl border border-slate-200 p-5">
              <p className="text-xs font-mono text-slate-500">SHIFT SESSIONS</p>
              <p className="text-3xl font-bold font-mono mt-2">{overview?.attendance.length ?? 0}</p>
            </div>
            <div className="bg-white rounded-2xl border border-slate-200 p-5">
              <p className="text-xs font-mono text-slate-500">MANAGED DEVICES</p>
              <p className="text-3xl font-bold font-mono mt-2">{overview?.devices.length ?? 0}</p>
            </div>
            <div className="bg-white rounded-2xl border border-slate-200 p-5">
              <p className="text-xs font-mono text-slate-500">MASKED WORK CALLS</p>
              <p className="text-3xl font-bold font-mono mt-2">{overview?.calls.length ?? 0}</p>
            </div>
          </section>

          <section className="max-w-7xl mx-auto mt-8 bg-white rounded-2xl border border-slate-200 p-6">
            <div className="flex flex-wrap items-center justify-between gap-2 mb-4">
              <h2 className="text-lg font-semibold">Recent Attendance Sessions</h2>
              <span className="text-xs font-mono text-slate-500">
                Live Shift Check: {now.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}
              </span>
            </div>
            <div className="overflow-x-auto">
              <table className="w-full text-sm text-left">
                <thead className="text-xs font-mono text-slate-500 border-b">
                  <tr>
                    <th className="py-2 pr-4">Employee ID</th>
                    <th className="py-2 pr-4">Date</th>
                    <th className="py-2 pr-4">Status</th>
                    <th className="py-2 pr-4">Assigned Shift</th>
                    <th className="py-2 pr-4">Site</th>
                    <th className="py-2">Geofence</th>
                  </tr>
                </thead>
                <tbody>
                  {(overview?.attendance ?? []).map((row) => {
                    const employee = overview?.employees.find(
                      (emp) =>
                        emp.id === row.employee_id ||
                        emp.employee_code.toUpperCase() === row.employee_code.toUpperCase(),
                    );
                    const shiftEval = evaluateAssignedShiftStatus(row, employee, now);
                    return (
                      <tr key={row.id} className="border-b last:border-0">
                        <td className="py-2.5 pr-4 font-mono">{row.employee_code}</td>
                        <td className="py-2.5 pr-4">{row.date_key}</td>
                        <td className="py-2.5 pr-4">{row.status}</td>
                        <td className="py-2.5 pr-4">
                          <div className="flex flex-col gap-0.5 items-start">
                            <span
                              className={`inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-xs font-medium border ${shiftEval.badgeClass}`}
                            >
                              {shiftEval.showPulse && (
                                <span className="h-1.5 w-1.5 rounded-full bg-current" />
                              )}
                              {shiftEval.label}
                            </span>
                            <span className="text-[11px] font-mono text-slate-400">
                              {shiftEval.windowLabel}
                            </span>
                          </div>
                        </td>
                        <td className="py-2.5 pr-4">{row.site_name}</td>
                        <td className="py-2.5">{row.within_geofence ? 'Verified' : 'Remote'}</td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </section>
        </>
      )}
    </main>
  );
}
