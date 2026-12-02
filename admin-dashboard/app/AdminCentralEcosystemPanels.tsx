'use client';

import React, { useEffect, useState } from 'react';

interface FloorStructureRow {
  id: string;
  company_id: string;
  floor_name: string;
  area_name: string;
  area_type: string;
  gender_scope: string;
  sort_order: number;
  is_active: boolean;
}

interface ShiftMobileRow {
  id: string;
  company_id: string;
  label: string;
  phone_number: string;
  shift_name: string;
  shift_window: string;
  priority_order: number;
  operational_purpose: string;
  is_active: boolean;
}

interface CampusGeofenceRow {
  id?: string;
  company_id: string;
  site_name: string;
  address: string;
  latitude: number;
  longitude: number;
  radius_meters: number;
  max_accuracy_meters: number;
  block_mock_locations: boolean;
  enforce_on_shift_login: boolean;
}

interface SupervisorShiftReportRow {
  id: string;
  company_id: string;
  supervisor_code: string;
  supervisor_name: string;
  supervisor_gender: string;
  shift_date: string;
  shift_name: string;
  status: string;
  confirmed_schedule: boolean;
  remarks: string;
}

interface FieldAuditRow {
  id: string;
  company_id: string;
  entity_type: string;
  action: string;
  field_name: string;
  old_value: string;
  new_value: string;
  actor_code: string;
  actor_role: string;
  created_at: string;
}

interface WorkplaceThemeRow {
  company_id: string;
  active_mode: string;
  festival_event_title: string;
  festival_theme_key: string;
  supervisor_duty_photo_access: boolean;
  updated_by_code?: string;
  updated_by_name?: string;
}

interface CompanyAdminRow {
  id: string;
  employee_code: string;
  full_name: string;
  company_id: string;
  company_name: string;
  assigned_site_name: string;
  is_active: boolean;
  admin_permissions_csv: string;
  last_login_at?: string | null;
}

interface AdminActivityRow {
  id: string;
  admin_code: string;
  action: string;
  detail: string;
  actor_code: string;
  created_at: string;
}

const ADMIN_PERMISSION_OPTIONS = [
  'STAFF_MANAGE',
  'MASTER_EXCEL_MANAGE',
  'FLOORS_MANAGE',
  'SHIFTS_MANAGE',
  'FESTIVAL_THEME_MANAGE',
  'SUPERVISOR_MANAGE',
  'REPORTS_VIEW',
  'AUDIT_VIEW',
] as const;

interface Props {
  token: string;
  isSuperAdmin: boolean;
  apiFetch: (path: string, authToken: string, init?: RequestInit) => Promise<any>;
  onBanner: (msg: string) => void;
}

export function AdminCentralEcosystemPanel({ token, isSuperAdmin, apiFetch, onBanner }: Props) {
  const [subTab, setSubTab] = useState<'STRUCTURES' | 'SHIFT_MOBILES' | 'GEOFENCE' | 'SUPERVISOR_BOARD' | 'THEMES' | 'ADMINS' | 'AUDITS'>('STRUCTURES');
  const [companyId, setCompanyId] = useState('comp-carelon');

  const [structures, setStructures] = useState<FloorStructureRow[]>([]);
  const [shiftMobiles, setShiftMobiles] = useState<ShiftMobileRow[]>([]);
  const [geofence, setGeofence] = useState<CampusGeofenceRow>({
    company_id: 'comp-carelon',
    site_name: 'Carelon Authorized Campus',
    address: 'Carelon Global Solutions Campus',
    latitude: 17.4486,
    longitude: 78.3908,
    radius_meters: 300,
    max_accuracy_meters: 85,
    block_mock_locations: true,
    enforce_on_shift_login: true,
  });
  const [board, setBoard] = useState<{
    onDuty: SupervisorShiftReportRow[];
    upcomingExpected: SupervisorShiftReportRow[];
    notReported: SupervisorShiftReportRow[];
    completed: SupervisorShiftReportRow[];
  }>({ onDuty: [], upcomingExpected: [], notReported: [], completed: [] });
  const [audits, setAudits] = useState<FieldAuditRow[]>([]);
  const [workplaceTheme, setWorkplaceTheme] = useState<WorkplaceThemeRow>({
    company_id: 'comp-carelon',
    active_mode: 'DUTY',
    festival_event_title: '',
    festival_theme_key: 'DEFAULT',
    supervisor_duty_photo_access: false,
  });
  const [companyAdmins, setCompanyAdmins] = useState<CompanyAdminRow[]>([]);
  const [selectedAdminActivity, setSelectedAdminActivity] = useState<{ adminCode: string; logs: AdminActivityRow[] } | null>(null);

  // Create Company Admin form (Super Admin only)
  const [newAdminCode, setNewAdminCode] = useState('');
  const [newAdminName, setNewAdminName] = useState('');
  const [newAdminPassword, setNewAdminPassword] = useState('Admin@KV2026');
  const [newAdminSite, setNewAdminSite] = useState('');
  const [newAdminPerms, setNewAdminPerms] = useState<string[]>(['ALL']);

  // Floor structure form
  const [floorName, setFloorName] = useState('1st Floor');
  const [areaName, setAreaName] = useState('');
  const [areaType, setAreaType] = useState('WORKSTATION_ZONE');
  const [genderScope, setGenderScope] = useState('GENERAL');
  const [csvImportText, setCsvImportText] = useState('');
  const [importPreview, setImportPreview] = useState<{
    validCount: number;
    errorCount: number;
    duplicateCount: number;
    errors: Array<{ rowNumber: number; message: string }>;
  } | null>(null);

  // Shift mobile form
  const [mobileLabel, setMobileLabel] = useState('');
  const [mobilePhone, setMobilePhone] = useState('');
  const [mobileShift, setMobileShift] = useState('1st Shift');
  const [mobileWindow, setMobileWindow] = useState('06:00 – 14:00');
  const [mobilePriority, setMobilePriority] = useState(1);
  const [mobilePurpose, setMobilePurpose] = useState('Primary Shift Operations Desk');

  async function loadAll() {
    try {
      const q = isSuperAdmin && companyId ? `?companyId=${encodeURIComponent(companyId)}&includeInactive=true` : '?includeInactive=true';
      const qShort = isSuperAdmin && companyId ? `?companyId=${encodeURIComponent(companyId)}` : '';
      const [strRes, mobRes, geoRes, brdRes, audRes, themeRes, adminsRes] = await Promise.all([
        apiFetch(`/api/v1/central/floor-structures${q}`, token),
        apiFetch(`/api/v1/central/shift-mobiles${q}`, token),
        apiFetch(`/api/v1/central/campus-geofence${qShort}`, token),
        apiFetch(`/api/v1/central/supervisor-shift-board${qShort}`, token),
        apiFetch(`/api/v1/central/activity-audits${qShort}`, token),
        apiFetch(`/api/v1/central/workplace-theme${qShort}`, token),
        isSuperAdmin ? apiFetch(`/api/v1/super-admin/company-admins${qShort}`, token) : Promise.resolve({ admins: [] }),
      ]);
      setStructures(strRes.structures || []);
      setShiftMobiles(mobRes.shiftMobiles || []);
      if (geoRes.geofence) setGeofence(geoRes.geofence);
      setBoard({
        onDuty: brdRes.onDuty || [],
        upcomingExpected: brdRes.upcomingExpected || [],
        notReported: brdRes.notReported || [],
        completed: brdRes.completed || [],
      });
      setAudits(audRes.audits || []);
      if (themeRes.theme) setWorkplaceTheme(themeRes.theme);
      if (isSuperAdmin) setCompanyAdmins(adminsRes.admins || []);
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  useEffect(() => {
    void loadAll();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [companyId, token]);

  async function handleSaveStructure(e: React.FormEvent) {
    e.preventDefault();
    try {
      await apiFetch('/api/v1/central/floor-structures', token, {
        method: 'POST',
        body: JSON.stringify({
          companyId,
          floorName,
          areaName,
          areaType,
          genderScope,
          isActive: true,
        }),
      });
      setAreaName('');
      onBanner('Floor/zone/wing saved and synced for Android devices.');
      await loadAll();
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  async function handleToggleStructure(row: FloorStructureRow) {
    try {
      await apiFetch(`/api/v1/central/floor-structures/${row.id}/status`, token, {
        method: 'PATCH',
        body: JSON.stringify({ companyId: row.company_id, isActive: !row.is_active }),
      });
      onBanner(`${row.area_name} ${row.is_active ? 'deactivated (history preserved)' : 'reactivated'}.`);
      await loadAll();
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  async function handleDownloadTemplate() {
    try {
      const res = await apiFetch('/api/v1/central/floor-structures/excel/template', token);
      const blob = new Blob([res.csvContent], { type: 'text/csv;charset=utf-8;' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = res.fileName || 'floor_structures_template.csv';
      a.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  async function handleExportStructures() {
    try {
      const res = await apiFetch(
        `/api/v1/central/floor-structures/excel/export?companyId=${encodeURIComponent(companyId)}`,
        token,
      );
      const blob = new Blob([res.csvContent], { type: 'text/csv;charset=utf-8;' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = res.fileName || 'floor_structures_export.csv';
      a.click();
      URL.revokeObjectURL(url);
      onBanner(`Exported ${res.rowCount} floor/zone/wing rows.`);
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  async function handlePreviewCsv() {
    try {
      const preview = await apiFetch('/api/v1/central/floor-structures/excel/preview', token, {
        method: 'POST',
        body: JSON.stringify({ csvContent: csvImportText }),
      });
      setImportPreview(preview);
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  async function handleConfirmCsv() {
    try {
      const res = await apiFetch('/api/v1/central/floor-structures/excel/confirm', token, {
        method: 'POST',
        body: JSON.stringify({ csvContent: csvImportText }),
      });
      setImportPreview(null);
      setCsvImportText('');
      onBanner(`Bulk imported ${res.applied} zones/wings with audit logging.`);
      await loadAll();
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  async function handleAddShiftMobile(e: React.FormEvent) {
    e.preventDefault();
    try {
      await apiFetch('/api/v1/central/shift-mobiles', token, {
        method: 'POST',
        body: JSON.stringify({
          companyId,
          label: mobileLabel,
          phoneNumber: mobilePhone,
          shiftName: mobileShift,
          shiftWindow: mobileWindow,
          priorityOrder: mobilePriority,
          operationalPurpose: mobilePurpose,
          isActive: true,
        }),
      });
      setMobileLabel('');
      setMobilePhone('');
      onBanner('Shift Mobile Number saved (Priority 1 always displayed first to all staff).');
      await loadAll();
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  async function handleDeleteShiftMobile(id: string) {
    try {
      await apiFetch(`/api/v1/central/shift-mobiles/${id}?companyId=${encodeURIComponent(companyId)}`, token, {
        method: 'DELETE',
      });
      onBanner('Shift Mobile Number removed.');
      await loadAll();
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  async function handleSaveGeofence(e: React.FormEvent) {
    e.preventDefault();
    try {
      await apiFetch('/api/v1/central/campus-geofence', token, {
        method: 'PUT',
        body: JSON.stringify({
          companyId,
          siteName: geofence.site_name,
          address: geofence.address,
          latitude: Number(geofence.latitude),
          longitude: Number(geofence.longitude),
          radiusMeters: Number(geofence.radius_meters),
          maxAccuracyMeters: Number(geofence.max_accuracy_meters),
          blockMockLocations: geofence.block_mock_locations,
          enforceOnShiftLogin: geofence.enforce_on_shift_login,
        }),
      });
      onBanner('Campus geofence perimeter updated and synced to Android clients.');
      await loadAll();
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  async function handleCorrectReport(row: SupervisorShiftReportRow, status: string) {
    try {
      await apiFetch(`/api/v1/central/supervisor-shift-reports/${row.id}/correct`, token, {
        method: 'PATCH',
        body: JSON.stringify({ status, shiftName: row.shift_name, remarks: `Admin corrected to ${status}` }),
      });
      onBanner(`Updated ${row.supervisor_name} to ${status} (audit logged).`);
      await loadAll();
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  async function handleSaveWorkplaceTheme(e: React.FormEvent) {
    e.preventDefault();
    try {
      await apiFetch('/api/v1/central/workplace-theme', token, {
        method: 'PUT',
        body: JSON.stringify({
          companyId,
          activeMode: workplaceTheme.active_mode,
          festivalEventTitle: workplaceTheme.festival_event_title,
          festivalThemeKey: workplaceTheme.festival_theme_key,
          supervisorDutyPhotoAccess: workplaceTheme.supervisor_duty_photo_access,
        }),
      });
      onBanner(
        `Festival Theme & Mode saved for ${workplaceTheme.company_id || companyId}. Synced exclusively to authorized users of that company.`,
      );
      await loadAll();
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  function toggleNewAdminPerm(perm: string) {
    if (perm === 'ALL') {
      setNewAdminPerms(['ALL']);
      return;
    }
    const base = newAdminPerms.filter((p) => p !== 'ALL');
    const next = base.includes(perm) ? base.filter((p) => p !== perm) : [...base, perm];
    setNewAdminPerms(next.length > 0 ? next : ['ALL']);
  }

  async function handleCreateCompanyAdmin(e: React.FormEvent) {
    e.preventDefault();
    try {
      await apiFetch('/api/v1/super-admin/company-admins', token, {
        method: 'POST',
        body: JSON.stringify({
          companyId,
          loginId: newAdminCode,
          displayName: newAdminName,
          password: newAdminPassword,
          assignedSiteName: newAdminSite,
          permissionsCsv: newAdminPerms.join(','),
        }),
      });
      setNewAdminCode('');
      setNewAdminName('');
      setNewAdminSite('');
      setNewAdminPerms(['ALL']);
      onBanner(`Company Admin created and assigned strictly to ${companyId}.`);
      await loadAll();
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  async function handleToggleAdminStatus(admin: CompanyAdminRow) {
    try {
      await apiFetch(`/api/v1/super-admin/company-admins/${admin.id}`, token, {
        method: 'PUT',
        body: JSON.stringify({
          loginId: admin.employee_code,
          displayName: admin.full_name,
          companyId: admin.company_id,
          assignedSiteName: admin.assigned_site_name,
          isActive: !admin.is_active,
          permissionsCsv: admin.admin_permissions_csv,
        }),
      });
      onBanner(`${admin.employee_code} ${admin.is_active ? 'suspended' : 'reactivated'}.`);
      await loadAll();
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  async function handleRemoveAdmin(admin: CompanyAdminRow) {
    try {
      await apiFetch(`/api/v1/super-admin/company-admins/${admin.id}`, token, {
        method: 'DELETE',
      });
      onBanner(`Removed Company Admin ${admin.employee_code}.`);
      await loadAll();
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  async function handleLoadAdminActivity(admin: CompanyAdminRow) {
    try {
      const res = await apiFetch(`/api/v1/super-admin/company-admins/${admin.id}/activity`, token);
      setSelectedAdminActivity({ adminCode: admin.employee_code, logs: res.activity || [] });
    } catch (err) {
      onBanner((err as Error).message);
    }
  }

  const tabs: Array<[typeof subTab, string]> = [
    ['STRUCTURES', 'Floors, Zones & Wings'],
    ['SHIFT_MOBILES', 'Shift Mobile Numbers (Priority 1)'],
    ['GEOFENCE', 'Campus Geofence'],
    ['THEMES', 'Company Festival Theme'],
    ['SUPERVISOR_BOARD', 'Supervisor Shift Report Board'],
    ...(isSuperAdmin ? ([['ADMINS', 'Admin Account Assignment']] as Array<[typeof subTab, string]>) : []),
    ['AUDITS', 'Field Activity Audit Log'],
  ];

  return (
    <section className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4 bg-white border border-slate-200 rounded-2xl p-5">
        <div>
          <p className="text-xs font-mono text-blue-600 uppercase">Centralized Multi-Company Operations</p>
          <h2 className="text-xl font-bold text-slate-900">Zones, Shift Mobiles, Festival Themes, Geofence & RBAC Admin Control</h2>
        </div>
        {isSuperAdmin && (
          <div className="flex items-center gap-2">
            <label className="text-xs font-semibold text-slate-600">Company Scope:</label>
            <input
              value={companyId}
              onChange={(e) => setCompanyId(e.target.value)}
              className="rounded-lg border border-slate-300 px-3 py-1.5 text-sm font-mono"
              placeholder="comp-carelon"
            />
          </div>
        )}
      </div>

      <div className="flex flex-wrap gap-2">
        {tabs.map(([id, label]) => (
          <button
            key={id}
            onClick={() => setSubTab(id)}
            className={`px-4 py-2 rounded-xl text-sm font-semibold transition ${
              subTab === id ? 'bg-blue-600 text-white' : 'bg-white border border-slate-200 text-slate-700 hover:bg-slate-100'
            }`}
          >
            {label}
          </button>
        ))}
      </div>

      {subTab === 'STRUCTURES' && (
        <div className="space-y-5">
          {isSuperAdmin && (
            <form onSubmit={handleSaveStructure} className="bg-white border border-slate-200 rounded-2xl p-5 grid grid-cols-1 md:grid-cols-5 gap-3">
              <input
                value={floorName}
                onChange={(e) => setFloorName(e.target.value)}
                placeholder="Floor (e.g. 1st Floor)"
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                required
              />
              <input
                value={areaName}
                onChange={(e) => setAreaName(e.target.value)}
                placeholder="Zone / Wing Name (e.g. Zone E)"
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                required
              />
              <select
                value={areaType}
                onChange={(e) => setAreaType(e.target.value)}
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="WORKSTATION_ZONE">Workstation Zone</option>
                <option value="PANTRY_WING">Pantry Wing</option>
                <option value="RESTROOM_WING">Restroom Wing</option>
                <option value="OTHER_OPERATIONAL_AREA">Other Operational Area</option>
              </select>
              <select
                value={genderScope}
                onChange={(e) => setGenderScope(e.target.value)}
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="GENERAL">General</option>
                <option value="MALE">Male Restroom</option>
                <option value="FEMALE">Female Restroom</option>
                <option value="INCLUSIVE">Inclusive Restroom</option>
              </select>
              <button type="submit" className="rounded-xl bg-blue-600 text-white font-semibold text-sm px-4 py-2 hover:bg-blue-500">
                Save & Sync Area
              </button>
            </form>
          )}

          {isSuperAdmin && (
            <div className="bg-white border border-slate-200 rounded-2xl p-5 space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="font-semibold text-slate-900">Excel / CSV Bulk Import & Export</h3>
                <div className="flex gap-2">
                  <button onClick={handleDownloadTemplate} className="rounded-lg border border-slate-300 px-3 py-1.5 text-xs font-semibold">
                    Download Template
                  </button>
                  <button onClick={handleExportStructures} className="rounded-lg border border-slate-300 px-3 py-1.5 text-xs font-semibold">
                    Export CSV
                  </button>
                </div>
              </div>
              <textarea
                rows={4}
                value={csvImportText}
                onChange={(e) => setCsvImportText(e.target.value)}
                placeholder="Paste CSV rows: company_id,floor_name,area_name,area_type,gender_scope,is_active"
                className="w-full rounded-xl border border-slate-300 p-3 text-xs font-mono"
              />
              <div className="flex gap-2">
                <button onClick={handlePreviewCsv} className="rounded-lg bg-slate-800 text-white px-4 py-2 text-xs font-semibold">
                  Validate & Preview Import
                </button>
                {importPreview && importPreview.validCount > 0 && (
                  <button onClick={handleConfirmCsv} className="rounded-lg bg-emerald-600 text-white px-4 py-2 text-xs font-semibold">
                    Confirm & Save ({importPreview.validCount} valid rows)
                  </button>
                )}
              </div>
              {importPreview && (
                <p className="text-xs text-slate-600">
                  Preview: {importPreview.validCount} valid • {importPreview.duplicateCount} duplicates • {importPreview.errorCount} errors
                </p>
              )}
            </div>
          )}

          <div className="bg-white border border-slate-200 rounded-2xl overflow-hidden">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 border-b border-slate-200 text-left">
                <tr>
                  <th className="p-3">Floor</th>
                  <th className="p-3">Area / Zone / Wing</th>
                  <th className="p-3">Category</th>
                  <th className="p-3">Restroom Scope</th>
                  <th className="p-3">Status</th>
                  {isSuperAdmin && <th className="p-3">Action</th>}
                </tr>
              </thead>
              <tbody>
                {structures.map((row) => (
                  <tr key={row.id} className="border-b border-slate-100">
                    <td className="p-3 font-medium">{row.floor_name}</td>
                    <td className="p-3">{row.area_name}</td>
                    <td className="p-3 font-mono text-xs">{row.area_type}</td>
                    <td className="p-3 font-mono text-xs">{row.gender_scope}</td>
                    <td className="p-3">
                      <span className={`px-2 py-0.5 rounded-full text-xs font-semibold ${row.is_active ? 'bg-emerald-100 text-emerald-700' : 'bg-slate-200 text-slate-600'}`}>
                        {row.is_active ? 'ACTIVE' : 'INACTIVE'}
                      </span>
                    </td>
                    {isSuperAdmin && (
                      <td className="p-3">
                        <button
                          onClick={() => handleToggleStructure(row)}
                          className="text-xs font-semibold text-blue-600 hover:underline"
                        >
                          {row.is_active ? 'Deactivate' : 'Reactivate'}
                        </button>
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {subTab === 'SHIFT_MOBILES' && (
        <div className="space-y-5">
          <form onSubmit={handleAddShiftMobile} className="bg-white border border-slate-200 rounded-2xl p-5 grid grid-cols-1 md:grid-cols-6 gap-3">
            <input value={mobileLabel} onChange={(e) => setMobileLabel(e.target.value)} placeholder="Label (e.g. Shift Desk #1)" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" required />
            <input value={mobilePhone} onChange={(e) => setMobilePhone(e.target.value)} placeholder="+91 9000100101" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" required />
            <input value={mobileShift} onChange={(e) => setMobileShift(e.target.value)} placeholder="1st Shift" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" />
            <input value={mobileWindow} onChange={(e) => setMobileWindow(e.target.value)} placeholder="06:00 – 14:00" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" />
            <input type="number" min={1} value={mobilePriority} onChange={(e) => setMobilePriority(Number(e.target.value))} placeholder="Priority" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" />
            <button type="submit" className="rounded-xl bg-blue-600 text-white font-semibold text-sm px-4 py-2">
              Add Shift Mobile
            </button>
            <input value={mobilePurpose} onChange={(e) => setMobilePurpose(e.target.value)} placeholder="Operational Purpose" className="md:col-span-6 rounded-xl border border-slate-300 px-3 py-2 text-sm" />
          </form>

          <div className="bg-white border border-slate-200 rounded-2xl overflow-hidden">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 border-b border-slate-200 text-left">
                <tr>
                  <th className="p-3">Priority</th>
                  <th className="p-3">Label</th>
                  <th className="p-3">Phone</th>
                  <th className="p-3">Shift</th>
                  <th className="p-3">Purpose</th>
                  <th className="p-3">Action</th>
                </tr>
              </thead>
              <tbody>
                {shiftMobiles.map((m) => (
                  <tr key={m.id} className="border-b border-slate-100">
                    <td className="p-3 font-mono font-bold text-blue-600">#{m.priority_order}</td>
                    <td className="p-3 font-medium">{m.label}</td>
                    <td className="p-3 font-mono">{m.phone_number}</td>
                    <td className="p-3">{m.shift_name} ({m.shift_window})</td>
                    <td className="p-3 text-slate-600">{m.operational_purpose}</td>
                    <td className="p-3">
                      <button onClick={() => handleDeleteShiftMobile(m.id)} className="text-xs font-semibold text-rose-600 hover:underline">
                        Delete
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {subTab === 'GEOFENCE' && (
        <form onSubmit={handleSaveGeofence} className="bg-white border border-slate-200 rounded-2xl p-6 space-y-4 max-w-2xl">
          <h3 className="font-bold text-slate-900">Per-Company Authorized Campus Geofence (Fail-Closed Shift Login)</h3>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
            <input value={geofence.site_name} onChange={(e) => setGeofence({ ...geofence, site_name: e.target.value })} disabled={!isSuperAdmin} placeholder="Campus Name" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" />
            <input value={geofence.address} onChange={(e) => setGeofence({ ...geofence, address: e.target.value })} disabled={!isSuperAdmin} placeholder="Campus Address" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" />
            <input type="number" step="any" value={geofence.latitude} onChange={(e) => setGeofence({ ...geofence, latitude: Number(e.target.value) })} disabled={!isSuperAdmin} placeholder="Latitude" className="rounded-xl border border-slate-300 px-3 py-2 text-sm font-mono" />
            <input type="number" step="any" value={geofence.longitude} onChange={(e) => setGeofence({ ...geofence, longitude: Number(e.target.value) })} disabled={!isSuperAdmin} placeholder="Longitude" className="rounded-xl border border-slate-300 px-3 py-2 text-sm font-mono" />
            <input type="number" value={geofence.radius_meters} onChange={(e) => setGeofence({ ...geofence, radius_meters: Number(e.target.value) })} disabled={!isSuperAdmin} placeholder="Radius (meters)" className="rounded-xl border border-slate-300 px-3 py-2 text-sm font-mono" />
            <input type="number" value={geofence.max_accuracy_meters} onChange={(e) => setGeofence({ ...geofence, max_accuracy_meters: Number(e.target.value) })} disabled={!isSuperAdmin} placeholder="Max GPS Accuracy (m)" className="rounded-xl border border-slate-300 px-3 py-2 text-sm font-mono" />
          </div>
          {isSuperAdmin && (
            <button type="submit" className="rounded-xl bg-blue-600 text-white px-5 py-2.5 text-sm font-semibold">
              Save Campus Boundary
            </button>
          )}
        </form>
      )}

      {subTab === 'THEMES' && (
        <form onSubmit={handleSaveWorkplaceTheme} className="bg-white border border-slate-200 rounded-2xl p-6 space-y-4 max-w-2xl">
          <div>
            <h3 className="font-bold text-slate-900">Company-Isolated Festival Theme & Workplace Mode</h3>
            <p className="text-xs text-slate-600 mt-1">
              Changes apply strictly to <span className="font-mono font-semibold">{workplaceTheme.company_id || companyId}</span> (Admin, Supervisors, and Staff). Other companies are completely isolated.
            </p>
          </div>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
            <select
              value={workplaceTheme.active_mode}
              onChange={(e) => setWorkplaceTheme({ ...workplaceTheme, active_mode: e.target.value })}
              className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="DUTY">DUTY MODE (Working Hours)</option>
              <option value="FESTIVAL">FESTIVAL MODE (Celebration Theme)</option>
            </select>
            <select
              value={workplaceTheme.festival_theme_key}
              onChange={(e) => setWorkplaceTheme({ ...workplaceTheme, festival_theme_key: e.target.value })}
              className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="DEFAULT">Default Workplace Theme</option>
              <option value="DIWALI">Diwali Festival Gold</option>
              <option value="PONGAL">Pongal Harvest Theme</option>
              <option value="HOLI">Holi Colors Theme</option>
              <option value="CHRISTMAS">Christmas & New Year</option>
              <option value="EID">Eid Celebration</option>
              <option value="ANNUAL_DAY">Company Annual Day</option>
            </select>
            <input
              value={workplaceTheme.festival_event_title}
              onChange={(e) => setWorkplaceTheme({ ...workplaceTheme, festival_event_title: e.target.value })}
              placeholder="Festival Event Title (e.g., Diwali Celebration 2026)"
              className="md:col-span-2 rounded-xl border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          <label className="flex items-center gap-2 text-sm text-slate-700">
            <input
              type="checkbox"
              checked={workplaceTheme.supervisor_duty_photo_access}
              onChange={(e) => setWorkplaceTheme({ ...workplaceTheme, supervisor_duty_photo_access: e.target.checked })}
            />
            Allow Company Supervisors to view Duty Photos
          </label>
          <button type="submit" className="rounded-xl bg-blue-600 text-white px-5 py-2.5 text-sm font-semibold hover:bg-blue-500">
            Save & Sync Company Theme
          </button>
        </form>
      )}

      {subTab === 'ADMINS' && isSuperAdmin && (
        <div className="space-y-5">
          <form onSubmit={handleCreateCompanyAdmin} className="bg-white border border-slate-200 rounded-2xl p-5 space-y-4">
            <h3 className="font-bold text-slate-900">Assign New Company / Site Admin Account</h3>
            <div className="grid grid-cols-1 md:grid-cols-4 gap-3">
              <input value={newAdminCode} onChange={(e) => setNewAdminCode(e.target.value)} placeholder="Login ID (e.g. CAR-ADMIN-2)" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" required />
              <input value={newAdminName} onChange={(e) => setNewAdminName(e.target.value)} placeholder="Display Name" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" required />
              <input value={newAdminSite} onChange={(e) => setNewAdminSite(e.target.value)} placeholder="Assigned Site (optional)" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" />
              <input type="password" value={newAdminPassword} onChange={(e) => setNewAdminPassword(e.target.value)} placeholder="Initial Password (8+ chars)" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" required />
            </div>
            <div className="flex flex-wrap gap-2 items-center">
              <span className="text-xs font-semibold text-slate-600">Permissions:</span>
              <button
                type="button"
                onClick={() => toggleNewAdminPerm('ALL')}
                className={`px-3 py-1 rounded-full text-xs font-semibold border ${newAdminPerms.includes('ALL') ? 'bg-blue-600 text-white border-blue-600' : 'bg-white text-slate-700 border-slate-300'}`}
              >
                ALL (Full Company Admin)
              </button>
              {ADMIN_PERMISSION_OPTIONS.map((perm) => (
                <button
                  key={perm}
                  type="button"
                  onClick={() => toggleNewAdminPerm(perm)}
                  className={`px-3 py-1 rounded-full text-xs font-semibold border ${!newAdminPerms.includes('ALL') && newAdminPerms.includes(perm) ? 'bg-emerald-600 text-white border-emerald-600' : 'bg-white text-slate-700 border-slate-300'}`}
                >
                  {perm}
                </button>
              ))}
            </div>
            <button type="submit" className="rounded-xl bg-blue-600 text-white px-5 py-2 text-sm font-semibold hover:bg-blue-500">
              Create & Assign Admin
            </button>
          </form>

          <div className="bg-white border border-slate-200 rounded-2xl overflow-hidden">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 border-b border-slate-200 text-left">
                <tr>
                  <th className="p-3">Login ID</th>
                  <th className="p-3">Name</th>
                  <th className="p-3">Company / Site</th>
                  <th className="p-3">Permissions</th>
                  <th className="p-3">Status</th>
                  <th className="p-3">Actions</th>
                </tr>
              </thead>
              <tbody>
                {companyAdmins.map((admin) => (
                  <tr key={admin.id} className="border-b border-slate-100">
                    <td className="p-3 font-mono font-semibold">{admin.employee_code}</td>
                    <td className="p-3">{admin.full_name}</td>
                    <td className="p-3">{admin.company_name} • {admin.assigned_site_name || 'All Sites'}</td>
                    <td className="p-3 font-mono text-xs">{admin.admin_permissions_csv}</td>
                    <td className="p-3">
                      <span className={`px-2 py-0.5 rounded-full text-xs font-semibold ${admin.is_active ? 'bg-emerald-100 text-emerald-700' : 'bg-rose-100 text-rose-700'}`}>
                        {admin.is_active ? 'ACTIVE' : 'SUSPENDED'}
                      </span>
                    </td>
                    <td className="p-3 flex gap-3">
                      <button onClick={() => handleToggleAdminStatus(admin)} className="text-xs font-semibold text-amber-600 hover:underline">
                        {admin.is_active ? 'Suspend' : 'Activate'}
                      </button>
                      <button onClick={() => handleLoadAdminActivity(admin)} className="text-xs font-semibold text-blue-600 hover:underline">
                        Activity
                      </button>
                      <button onClick={() => handleRemoveAdmin(admin)} className="text-xs font-semibold text-rose-600 hover:underline">
                        Remove
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {selectedAdminActivity && (
            <div className="bg-white border border-slate-200 rounded-2xl p-5 space-y-2">
              <div className="flex items-center justify-between">
                <h4 className="font-bold text-slate-900">Login & Activity History — {selectedAdminActivity.adminCode}</h4>
                <button onClick={() => setSelectedAdminActivity(null)} className="text-xs text-slate-500 hover:underline">Close</button>
              </div>
              {selectedAdminActivity.logs.length === 0 ? (
                <p className="text-xs text-slate-500">No activity recorded yet.</p>
              ) : (
                selectedAdminActivity.logs.map((entry) => (
                  <div key={entry.id} className="flex items-center justify-between border-b border-slate-100 py-1.5 text-xs">
                    <span><strong className="font-mono">{entry.action}</strong> — {entry.detail} (by {entry.actor_code})</span>
                    <span className="font-mono text-slate-500">{new Date(entry.created_at).toLocaleString()}</span>
                  </div>
                ))
              )}
            </div>
          )}
        </div>
      )}

      {subTab === 'SUPERVISOR_BOARD' && (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <div className="bg-white border border-emerald-200 rounded-2xl p-5 space-y-2">
            <h3 className="font-bold text-emerald-700">ON DUTY ({board.onDuty.length})</h3>
            {board.onDuty.map((r) => (
              <div key={r.id} className="flex items-center justify-between border-b border-slate-100 py-2 text-sm">
                <span>{r.supervisor_name} ({r.supervisor_gender}) — On Duty – {r.shift_name}</span>
                <button onClick={() => handleCorrectReport(r, 'SHIFT_COMPLETED')} className="text-xs text-blue-600 font-semibold">
                  Mark Completed
                </button>
              </div>
            ))}
          </div>
          <div className="bg-white border border-blue-200 rounded-2xl p-5 space-y-2">
            <h3 className="font-bold text-blue-700">UPCOMING CONFIRMED — EXPECTED ({board.upcomingExpected.length})</h3>
            {board.upcomingExpected.map((r) => (
              <div key={r.id} className="flex items-center justify-between border-b border-slate-100 py-2 text-sm">
                <span>{r.supervisor_name} — {r.shift_name} (Expected)</span>
                <button onClick={() => handleCorrectReport(r, 'ABSENT')} className="text-xs text-amber-600 font-semibold">
                  Mark Absent
                </button>
              </div>
            ))}
          </div>
        </div>
      )}

      {subTab === 'AUDITS' && (
        <div className="bg-white border border-slate-200 rounded-2xl overflow-hidden">
          <table className="w-full text-xs">
            <thead className="bg-slate-50 border-b border-slate-200 text-left">
              <tr>
                <th className="p-3">Entity</th>
                <th className="p-3">Action</th>
                <th className="p-3">Field</th>
                <th className="p-3">Old → New</th>
                <th className="p-3">Actor</th>
                <th className="p-3">Time</th>
              </tr>
            </thead>
            <tbody>
              {audits.map((a) => (
                <tr key={a.id} className="border-b border-slate-100">
                  <td className="p-3 font-mono">{a.entity_type}</td>
                  <td className="p-3 font-semibold">{a.action}</td>
                  <td className="p-3 font-mono">{a.field_name}</td>
                  <td className="p-3">{a.old_value || '—'} → {a.new_value}</td>
                  <td className="p-3">{a.actor_code} ({a.actor_role})</td>
                  <td className="p-3 font-mono">{new Date(a.created_at).toLocaleString()}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
