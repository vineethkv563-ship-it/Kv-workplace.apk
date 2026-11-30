'use client';

import React, { useEffect, useState } from 'react';

interface CompanyAdminRow {
  id: string;
  employee_code: string;
  full_name: string;
  company_id: string;
  company_name: string;
  is_active: boolean;
  last_login_at?: string | null;
  admin_permissions_csv?: string;
}

interface BatteryRecordRow {
  id: string;
  company_name: string;
  employee_code: string;
  employee_name: string;
  app_name: string;
  package_name: string;
  is_unauthorized_app: boolean;
  battery_percent: number | null;
  estimated_mah: number | null;
  attribution_status: string;
  foreground_minutes: number;
  date_key: string;
}

interface BatteryAlertRow {
  id: string;
  company_name: string;
  employee_code: string;
  employee_name: string;
  app_name: string;
  battery_percent: number | null;
  attribution_status: string;
  foreground_minutes: number;
  status: string;
  message: string;
  created_at: string;
}

export function AdminPlatformUpgradePanels({
  apiBaseUrl,
  authToken,
  isSuperAdmin,
}: {
  apiBaseUrl: string;
  authToken: string;
  isSuperAdmin: boolean;
}) {
  const [admins, setAdmins] = useState<CompanyAdminRow[]>([]);
  const [batteryRecords, setBatteryRecords] = useState<BatteryRecordRow[]>([]);
  const [batteryAlerts, setBatteryAlerts] = useState<BatteryAlertRow[]>([]);
  const [statusMessage, setStatusMessage] = useState<string>('');
  const [newAdmin, setNewAdmin] = useState({
    companyId: '',
    loginId: 'Admin-1',
    adminName: '',
    initialPassword: '',
  });

  const headers = {
    'Content-Type': 'application/json',
    Authorization: `Bearer ${authToken}`,
  };

  async function refreshData() {
    try {
      if (isSuperAdmin) {
        const res = await fetch(`${apiBaseUrl}/api/v1/super-admin/company-admins`, { headers });
        if (res.ok) {
          const data = await res.json();
          setAdmins(data.admins || []);
        }
      }
      const batRes = await fetch(`${apiBaseUrl}/api/v1/battery/dashboard`, { headers });
      if (batRes.ok) {
        const bat = await batRes.json();
        setBatteryRecords(bat.records || []);
        setBatteryAlerts(bat.alerts || []);
      }
    } catch {
      setStatusMessage('Unable to reach backend API. Verify server connection.');
    }
  }

  useEffect(() => {
    if (authToken) {
      refreshData();
    }
  }, [authToken, isSuperAdmin]);

  async function handleCreateAdmin(e: React.FormEvent) {
    e.preventDefault();
    setStatusMessage('');
    const res = await fetch(`${apiBaseUrl}/api/v1/super-admin/company-admins`, {
      method: 'POST',
      headers,
      body: JSON.stringify(newAdmin),
    });
    const payload = await res.json();
    if (!res.ok) {
      setStatusMessage(payload.message || 'Failed to create company admin.');
      return;
    }
    setStatusMessage(`Created Admin ${newAdmin.loginId} securely.`);
    setNewAdmin({ companyId: newAdmin.companyId, loginId: '', adminName: '', initialPassword: '' });
    refreshData();
  }

  return (
    <div className="space-y-6">
      {statusMessage && (
        <div className="rounded-lg border border-blue-500/30 bg-blue-950/40 px-4 py-3 text-sm text-blue-200">
          {statusMessage}
        </div>
      )}

      {isSuperAdmin && (
        <section className="rounded-xl border border-slate-800 bg-slate-900/80 p-5 space-y-4">
          <div className="flex items-center justify-between">
            <div>
              <h2 className="text-lg font-semibold text-white">Company Admin Accounts (Super Admin)</h2>
              <p className="text-xs text-slate-400">
                Default 5 Admin accounts per company (expandable). Passwords are hashed and never displayed in plain text.
              </p>
            </div>
            <button
              onClick={refreshData}
              className="rounded-lg bg-slate-800 px-3 py-1.5 text-xs font-medium text-slate-200 hover:bg-slate-700"
            >
              Refresh
            </button>
          </div>

          <form onSubmit={handleCreateAdmin} className="grid grid-cols-1 gap-3 md:grid-cols-5">
            <input
              placeholder="Company ID"
              value={newAdmin.companyId}
              onChange={(e) => setNewAdmin({ ...newAdmin, companyId: e.target.value })}
              className="rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
              required
            />
            <input
              placeholder="Login ID (e.g. Admin-1)"
              value={newAdmin.loginId}
              onChange={(e) => setNewAdmin({ ...newAdmin, loginId: e.target.value })}
              className="rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
              required
            />
            <input
              placeholder="Admin Display Name"
              value={newAdmin.adminName}
              onChange={(e) => setNewAdmin({ ...newAdmin, adminName: e.target.value })}
              className="rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
              required
            />
            <input
              type="password"
              placeholder="Initial Password (8+ chars)"
              value={newAdmin.initialPassword}
              onChange={(e) => setNewAdmin({ ...newAdmin, initialPassword: e.target.value })}
              className="rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
              required
            />
            <button
              type="submit"
              className="rounded-lg bg-blue-600 px-4 py-2 text-sm font-semibold text-white hover:bg-blue-500"
            >
              Create Admin
            </button>
          </form>

          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm text-slate-300">
              <thead className="border-b border-slate-800 text-xs uppercase text-slate-400">
                <tr>
                  <th className="py-2 pr-4">Company</th>
                  <th className="py-2 pr-4">Login ID</th>
                  <th className="py-2 pr-4">Admin Name</th>
                  <th className="py-2 pr-4">Status</th>
                  <th className="py-2">Last Login</th>
                </tr>
              </thead>
              <tbody>
                {admins.map((a) => (
                  <tr key={a.id} className="border-b border-slate-800/60">
                    <td className="py-2 pr-4">{a.company_name}</td>
                    <td className="py-2 pr-4 font-mono text-blue-300">{a.employee_code}</td>
                    <td className="py-2 pr-4">{a.full_name}</td>
                    <td className="py-2 pr-4">
                      <span
                        className={`rounded-full px-2 py-0.5 text-xs ${
                          a.is_active ? 'bg-emerald-900/60 text-emerald-300' : 'bg-rose-900/60 text-rose-300'
                        }`}
                      >
                        {a.is_active ? 'ACTIVE' : 'DEACTIVATED'}
                      </span>
                    </td>
                    <td className="py-2 text-xs text-slate-400">{a.last_login_at || 'Never'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}

      <section className="rounded-xl border border-slate-800 bg-slate-900/80 p-5 space-y-4">
        <div>
          <h2 className="text-lg font-semibold text-white">Duty-Hours Battery Consumption Monitor</h2>
          <p className="text-xs text-slate-400">
            Active strictly during duty hours. Where Android restricts per-app mAh attribution, entries transparently display &quot;Data Unavailable&quot;.
          </p>
        </div>

        {batteryAlerts.length > 0 && (
          <div className="space-y-2">
            <h3 className="text-sm font-semibold text-rose-300">Unauthorized App Alerts ({batteryAlerts.length})</h3>
            {batteryAlerts.slice(0, 6).map((alert) => (
              <div key={alert.id} className="rounded-lg border border-rose-500/30 bg-rose-950/30 p-3 text-xs text-rose-100">
                <div className="font-semibold">
                  {alert.employee_name} ({alert.employee_code}) • {alert.app_name} •{' '}
                  {alert.attribution_status === 'REPORTED' && alert.battery_percent != null
                    ? `${alert.battery_percent.toFixed(1)}%`
                    : 'Data Unavailable'}{' '}
                  ({alert.foreground_minutes} min)
                </div>
                <div className="text-rose-200/80">{alert.message}</div>
              </div>
            ))}
          </div>
        )}

        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm text-slate-300">
            <thead className="border-b border-slate-800 text-xs uppercase text-slate-400">
              <tr>
                <th className="py-2 pr-4">Company</th>
                <th className="py-2 pr-4">Employee</th>
                <th className="py-2 pr-4">Application</th>
                <th className="py-2 pr-4">Battery %</th>
                <th className="py-2">Active Time</th>
              </tr>
            </thead>
            <tbody>
              {batteryRecords.slice(0, 20).map((r) => (
                <tr key={r.id} className="border-b border-slate-800/60">
                  <td className="py-2 pr-4">{r.company_name}</td>
                  <td className="py-2 pr-4">
                    {r.employee_name} ({r.employee_code})
                  </td>
                  <td className="py-2 pr-4">{r.app_name}</td>
                  <td className="py-2 pr-4 font-mono">
                    {r.attribution_status === 'REPORTED' && r.battery_percent != null
                      ? `${r.battery_percent.toFixed(1)}%`
                      : 'Data Unavailable'}
                  </td>
                  <td className="py-2">{r.foreground_minutes} min</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
