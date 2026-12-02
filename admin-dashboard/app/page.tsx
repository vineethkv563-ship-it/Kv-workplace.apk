'use client';

import React, { useEffect, useMemo, useState } from 'react';
import {
  AdminAppUpdatesPanel,
  AdminSystemInfoPanel,
  AppVersionRecord,
  DeviceVersionReport,
  ProtectedSystemInfo,
} from './AdminVersionAndSystemPanels';
import {
  AdminFeedbackHubPanel,
  AdminMasterStaffPanel,
  AdminShiftRosterMonitorPanel,
  DailyRosterRecord,
  FeedbackRecord,
  ImportHistoryRecord,
} from './AdminMasterStaffAndFeedbackPanels';
import {
  AdminAiChatbotPanel,
  AdminOrgShiftsAndWeeklyRosterPanel,
  AdminPasswordAndDataResetPanel,
} from './AdminEnterprisePortalPanels';
import { AdminOrgManagementPanel } from './AdminOrgManagementPanel';
import { AdminCentralEcosystemPanel } from './AdminCentralEcosystemPanels';
import { onAuthStateChanged, User } from 'firebase/auth';
import {
  DEFAULT_FIRESTORE_DATABASE_ID,
  getFirebaseMissingEnvKeys,
  getFirebaseServices,
  isFirebaseWebConfigured,
  signInWithGooglePopup,
} from './firebaseClient';
import { FirebaseCloudAdminPortal } from './FirebaseCloudAdminPortal';

type AdminSection =
  | 'OVERVIEW'
  | 'CENTRAL_ECOSYSTEM'
  | 'ORGANIZATIONS'
  | 'AI_ASSISTANT'
  | 'ORG_SHIFTS_ROSTER'
  | 'PASSWORDS_RESET'
  | 'MASTER_STAFF'
  | 'ROSTERS'
  | 'STAFF'
  | 'LOCATIONS'
  | 'FLOOR_ASSIGNMENTS'
  | 'SHIFTS'
  | 'COMPLAINTS'
  | 'MOVEMENT'
  | 'FEEDBACK'
  | 'APP_UPDATES'
  | 'SYSTEM_INFO';

interface DashboardSummary {
  total_employees: number;
  total_supervisors: number;
  active_staff: number;
  active_shifts: number;
  completed_shifts: number;
  total_complaints: number;
  new_complaints: number;
  pending_complaints: number;
  in_progress_complaints: number;
  resolved_complaints: number;
  start_overdue_complaints: number;
  completion_overdue_complaints: number;
  emergency_unlocks: number;
  total_movement_alerts: number;
  acknowledged_alerts: number;
  unresolved_alerts: number;
  movement_resumed_alerts: number;
  escalated_alerts: number;
}

interface StaffItem {
  id: string;
  employee_code: string;
  full_name: string;
  contact_number: string;
  role: string;
  department: string;
  designation: string;
  assigned_floor_name: string;
  assigned_area_name: string;
  is_active: boolean;
  movement_monitoring_enabled: boolean;
  current_shift_status?: string | null;
  server_login_at?: string | null;
  last_login_at?: string | null;
}

interface FloorItem {
  id: string;
  name: string;
  sort_order: number;
  is_active: boolean;
}

interface AreaItem {
  id: string;
  floor_id: string;
  name: string;
  sort_order: number;
  is_active: boolean;
}

interface LocationItem {
  id: string;
  floor_id: string;
  area_id: string;
  name: string;
  sort_order: number;
  is_active: boolean;
}

interface CategoryItem {
  id: string;
  name: string;
  is_active: boolean;
}

interface FloorAssignmentItem {
  id: string;
  employee_id: string;
  employee_code: string;
  employee_name: string;
  floor_id: string;
  floor_name: string;
  area_id: string;
  area_name: string;
  assigned_by_code: string;
  assigned_at: string;
  working_status?: string;
}

interface AssignmentHistoryItem {
  id: string;
  employee_code: string;
  employee_name: string;
  previous_floor_name?: string | null;
  previous_area_name?: string | null;
  new_floor_name?: string | null;
  new_area_name?: string | null;
  changed_by_code: string;
  reason: string;
  changed_at: string;
}

interface ShiftItem {
  id: string;
  employee_id: string;
  employee_code: string;
  employee_name: string;
  floor_name: string;
  area_name: string;
  server_login_at: string;
  nine_hour_unlock_at: string;
  server_logout_at?: string | null;
  status: string;
  emergency_unlocked: boolean;
  emergency_unlock_reason: string;
  remaining_unlock_seconds?: number;
}

interface EmergencyUnlockItem {
  id: string;
  employee_code: string;
  employee_name: string;
  admin_code: string;
  reason: string;
  unlocked_at: string;
}

interface ComplaintItem {
  id: string;
  complaint_code: string;
  floor_name: string;
  area_name: string;
  location_name: string;
  category: string;
  description: string;
  priority: string;
  status: string;
  reported_by_code: string;
  reported_by_name: string;
  assigned_staff_code?: string | null;
  assigned_staff_name?: string | null;
  submitted_at: string;
  start_deadline_at: string;
  work_started_at?: string | null;
  completion_deadline_at?: string | null;
  completed_at?: string | null;
  completion_photo_url?: string | null;
  completion_remarks?: string;
  admin_remarks?: string;
}

interface MovementSettings {
  is_enabled: boolean;
  inactivity_threshold_minutes: number;
  location_tolerance_meters: number;
  monitoring_start_hour: number;
  monitoring_end_hour: number;
  check_frequency_seconds: number;
  disabled_floors: string[];
  disabled_staff_codes: string[];
}

interface MovementAlertItem {
  id: string;
  alert_code: string;
  employee_code: string;
  employee_name: string;
  floor_name: string;
  area_name: string;
  last_movement_at: string;
  alert_created_at: string;
  inactivity_minutes: number;
  data_availability?: string;
  status: string;
  acknowledged_by_code?: string | null;
  acknowledged_at?: string | null;
  resolved_at?: string | null;
  escalated_at?: string | null;
  remarks: string;
}

interface MovementSummaryMetrics {
  activeMonitoringStaff: number;
  totalAlerts: number;
  acknowledgedAlerts: number;
  unresolvedAlerts: number;
  movementResumedAlerts: number;
  monitoringUnavailableCount: number;
  escalatedAlerts: number;
}

const API_URL = process.env.NEXT_PUBLIC_API_URL || 'http://localhost:4000';

const COMPLAINT_STATUSES = [
  'SUBMITTED',
  'PENDING',
  'ASSIGNED',
  'IN_PROGRESS',
  'START_TIME_OVERDUE',
  'COMPLETION_TIME_OVERDUE',
  'ON_HOLD',
  'RESOLVED',
  'REJECTED',
];

function formatDurationSeconds(sec: number): string {
  const s = Math.max(0, Math.floor(sec));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  return `${h}h ${String(m).padStart(2, '0')}m`;
}

function downloadCsv(filename: string, headers: string[], rows: Array<Array<string | number>>) {
  const escape = (v: string | number) => `"${String(v ?? '').replace(/"/g, '""')}"`;
  const lines = [headers.join(','), ...rows.map((r) => r.map(escape).join(','))];
  const blob = new Blob([lines.join('\n')], { type: 'text/csv;charset=utf-8;' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

export default function MasterAdminPortalPage() {
  // Dual-mode backend connection: Live Firebase Cloud Sync (default) or Self-Hosted NestJS/PostgreSQL Server
  const [authMode, setAuthMode] = useState<'CLOUD' | 'SERVER'>('CLOUD');
  const [firebaseUser, setFirebaseUser] = useState<User | null>(null);
  const [firebaseAuthChecked, setFirebaseAuthChecked] = useState(false);
  const [cloudSignInBusy, setCloudSignInBusy] = useState(false);
  const [cloudAuthError, setCloudAuthError] = useState<string | null>(null);

  // Auth state held strictly in memory (never localStorage)
  const [adminId, setAdminId] = useState('admin');
  const [password, setPassword] = useState('');
  const [token, setToken] = useState<string | null>(null);
  const [authError, setAuthError] = useState<string | null>(null);
  const [banner, setBanner] = useState<string | null>(null);
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);
  const [section, setSection] = useState<AdminSection>('OVERVIEW');

  // Core synchronized datasets
  const [summary, setSummary] = useState<DashboardSummary | null>(null);
  const [staff, setStaff] = useState<StaffItem[]>([]);
  const [floors, setFloors] = useState<FloorItem[]>([]);
  const [areas, setAreas] = useState<AreaItem[]>([]);
  const [locations, setLocations] = useState<LocationItem[]>([]);
  const [categories, setCategories] = useState<CategoryItem[]>([]);
  const [assignments, setAssignments] = useState<FloorAssignmentItem[]>([]);
  const [assignmentHistory, setAssignmentHistory] = useState<AssignmentHistoryItem[]>([]);
  const [shifts, setShifts] = useState<ShiftItem[]>([]);
  const [emergencyUnlocks, setEmergencyUnlocks] = useState<EmergencyUnlockItem[]>([]);
  const [complaints, setComplaints] = useState<ComplaintItem[]>([]);
  const [movementSettings, setMovementSettings] = useState<MovementSettings | null>(null);
  const [movementAlerts, setMovementAlerts] = useState<MovementAlertItem[]>([]);
  const [appVersions, setAppVersions] = useState<AppVersionRecord[]>([]);
  const [installedDevices, setInstalledDevices] = useState<DeviceVersionReport[]>([]);
  const [systemInfo, setSystemInfo] = useState<ProtectedSystemInfo | null>(null);
  const [importHistory, setImportHistory] = useState<ImportHistoryRecord[]>([]);
  const [dailyRosters, setDailyRosters] = useState<DailyRosterRecord[]>([]);
  const [feedbackList, setFeedbackList] = useState<FeedbackRecord[]>([]);
  const [showDeveloperNav, setShowDeveloperNav] = useState(false);
  const [isSuperAdmin, setIsSuperAdmin] = useState(false);

  // Form states
  const [newStaffCode, setNewStaffCode] = useState('');
  const [newStaffName, setNewStaffName] = useState('');
  const [newStaffPhone, setNewStaffPhone] = useState('');
  const [newStaffRole, setNewStaffRole] = useState<'EMPLOYEE' | 'SUPERVISOR'>('EMPLOYEE');
  const [newStaffFloor, setNewStaffFloor] = useState('7th Floor');

  const [newFloorName, setNewFloorName] = useState('');
  const [selectedConfigFloorId, setSelectedConfigFloorId] = useState('');
  const [newAreaName, setNewAreaName] = useState('');
  const [selectedConfigAreaId, setSelectedConfigAreaId] = useState('');
  const [newLocationName, setNewLocationName] = useState('');
  const [newCategoryName, setNewCategoryName] = useState('');

  const [assignEmpId, setAssignEmpId] = useState('');
  const [assignFloorId, setAssignFloorId] = useState('');
  const [assignAreaId, setAssignAreaId] = useState('');
  const [assignReason, setAssignReason] = useState('');
  const [allowMultipleAreas, setAllowMultipleAreas] = useState(false);

  const [unlockShiftId, setUnlockShiftId] = useState<string | null>(null);
  const [unlockReason, setUnlockReason] = useState('');

  const [complaintSearch, setComplaintSearch] = useState('');
  const [complaintFloorFilter, setComplaintFloorFilter] = useState('ALL');
  const [complaintStatusFilter, setComplaintStatusFilter] = useState('ALL');
  const [reassignComplaintId, setReassignComplaintId] = useState<string | null>(null);
  const [reassignTargetStaffId, setReassignTargetStaffId] = useState('');
  const [reassignReason, setReassignReason] = useState('');

  const [movementFloorFilter, setMovementFloorFilter] = useState('ALL');
  const [movementAreaFilter, setMovementAreaFilter] = useState('ALL');
  const [movementStatusFilter, setMovementStatusFilter] = useState('ALL');
  const [movementStaffSearch, setMovementStaffSearch] = useState('');
  const [movementDateFilter, setMovementDateFilter] = useState('');
  const [movementSummary, setMovementSummary] = useState<MovementSummaryMetrics | null>(null);

  async function apiFetch(path: string, authToken: string, init?: RequestInit) {
    const res = await fetch(`${API_URL}${path}`, {
      ...init,
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${authToken}`,
        ...(init?.headers || {}),
      },
    });
    if (!res.ok) {
      const errData = await res.json().catch(() => ({ message: res.statusText }));
      throw new Error(errData.message || `Request failed (${res.status})`);
    }
    return res.json();
  }

  async function refreshAll(authToken: string) {
    const [sum, stf, loc, asgn, shf, cmp, mvSet, mvAl] = await Promise.all([
      apiFetch('/api/v1/admin/dashboard/summary', authToken),
      apiFetch('/api/v1/admin/staff', authToken),
      apiFetch('/api/v1/admin/locations/all', authToken),
      apiFetch('/api/v1/admin/floor-assignments', authToken),
      apiFetch('/api/v1/admin/shifts', authToken),
      apiFetch('/api/v1/complaints', authToken),
      apiFetch('/api/v1/admin/movement/settings', authToken),
      apiFetch('/api/v1/movement/alerts', authToken),
    ]);
    setSummary(sum);
    setStaff(stf.staff || []);
    setFloors(loc.floors || []);
    setAreas(loc.areas || []);
    setLocations(loc.locations || []);
    setCategories(loc.categories || []);
    setAssignments(asgn.assignments || []);
    setAssignmentHistory(asgn.history || []);
    setShifts(shf.shifts || []);
    setEmergencyUnlocks(shf.emergencyUnlocks || []);
    setComplaints(cmp.complaints || []);
    setMovementSettings(mvSet.settings || null);
    setMovementAlerts(mvAl.alerts || []);
    setMovementSummary(mvAl.summary || null);

    const [verRes, sysRes, histRes, rosterRes, fbRes] = await Promise.all([
      apiFetch('/api/v1/admin/app-versions', authToken).catch(() => ({ versions: [], installedDevices: [] })),
      apiFetch('/api/v1/admin/system-info', authToken).catch(() => null),
      apiFetch('/api/v1/admin/master-staff/import-history', authToken).catch(() => ({ history: [] })),
      apiFetch('/api/v1/roster', authToken).catch(() => ({ rosters: [] })),
      apiFetch('/api/v1/feedback', authToken).catch(() => ({ feedback: [] })),
    ]);
    setAppVersions(verRes.versions || []);
    setInstalledDevices(verRes.installedDevices || []);
    if (sysRes) setSystemInfo(sysRes);
    setImportHistory(histRes.history || []);
    setDailyRosters(rosterRes.rosters || []);
    setFeedbackList(fbRes.feedback || []);

    if (!selectedConfigFloorId && loc.floors?.length) setSelectedConfigFloorId(loc.floors[0].id);
    if (!assignFloorId && loc.floors?.length) setAssignFloorId(loc.floors[0].id);
    if (!assignEmpId && stf.staff?.length) setAssignEmpId(stf.staff[0].id);
  }

  useEffect(() => {
    const services = getFirebaseServices();
    if (!services) {
      setFirebaseAuthChecked(true);
      return;
    }
    const unsubscribe = onAuthStateChanged(services.auth, (u) => {
      setFirebaseUser(u);
      setFirebaseAuthChecked(true);
    });
    return () => unsubscribe();
  }, []);

  useEffect(() => {
    if (!token) return;
    const id = setInterval(() => {
      void refreshAll(token);
    }, 20_000);
    return () => clearInterval(id);
  }, [token]);

  async function handleGoogleCloudSignIn() {
    setCloudAuthError(null);
    setCloudSignInBusy(true);
    try {
      const signedInUser = await signInWithGooglePopup();
      setFirebaseUser(signedInUser);
      setAuthMode('CLOUD');
    } catch (err) {
      setCloudAuthError((err as Error).message || 'Google Sign-In failed.');
    } finally {
      setCloudSignInBusy(false);
    }
  }

  async function handleAdminLogin(e: React.FormEvent) {
    e.preventDefault();
    setAuthError(null);
    try {
      const res = await fetch(`${API_URL}/api/v1/auth/admin/login`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ adminId, password }),
      });
      if (!res.ok) {
        const d = await res.json().catch(() => ({ message: 'Login failed' }));
        setAuthError(d.message || 'Invalid admin ID or password.');
        return;
      }
      const data = await res.json();
      let superFlag = Boolean(
        data?.user?.isSuperAdmin ||
          data?.employee?.is_super_admin ||
          data?.isSuperAdmin ||
          adminId.trim().toLowerCase() === 'admin',
      );
      try {
        const parts = String(data.accessToken || '').split('.');
        if (parts.length === 3) {
          const payload = JSON.parse(atob(parts[1].replace(/-/g, '+').replace(/_/g, '/')));
          if (typeof payload.isSuperAdmin === 'boolean') {
            superFlag = payload.isSuperAdmin;
          }
        }
      } catch {
        // Fallback to response metadata
      }
      setIsSuperAdmin(superFlag);
      setToken(data.accessToken);
      await refreshAll(data.accessToken);
    } catch {
      setAuthError('Unable to reach central backend API.');
    }
  }

  async function handleAddStaff(e: React.FormEvent) {
    e.preventDefault();
    if (!token) return;
    try {
      await apiFetch('/api/v1/admin/staff', token, {
        method: 'POST',
        body: JSON.stringify({
          employeeCode: newStaffCode,
          fullName: newStaffName,
          phoneNumber: newStaffPhone,
          role: newStaffRole,
          assignedFloorName: newStaffFloor,
        }),
      });
      setNewStaffCode('');
      setNewStaffName('');
      setNewStaffPhone('');
      setBanner('Staff account registered with Employee ID & mobile number.');
      await refreshAll(token);
    } catch (err) {
      setBanner((err as Error).message);
    }
  }

  async function handleToggleStaffActive(emp: StaffItem) {
    if (!token) return;
    await apiFetch(`/api/v1/admin/staff/${emp.id}`, token, {
      method: 'PUT',
      body: JSON.stringify({ isActive: !emp.is_active }),
    });
    setBanner(`${emp.employee_code} marked ${!emp.is_active ? 'Active' : 'Inactive'}.`);
    await refreshAll(token);
  }

  async function handleAddFloor(e: React.FormEvent) {
    e.preventDefault();
    if (!token || !newFloorName.trim()) return;
    await apiFetch('/api/v1/admin/floors', token, {
      method: 'POST',
      body: JSON.stringify({ name: newFloorName.trim(), sortOrder: floors.length }),
    });
    setNewFloorName('');
    setBanner('Dynamic floor added and synced to Supervisor app.');
    await refreshAll(token);
  }

  async function handleAddArea(e: React.FormEvent) {
    e.preventDefault();
    if (!token || !selectedConfigFloorId || !newAreaName.trim()) return;
    await apiFetch('/api/v1/admin/areas', token, {
      method: 'POST',
      body: JSON.stringify({ floorId: selectedConfigFloorId, name: newAreaName.trim() }),
    });
    setNewAreaName('');
    setBanner('Dynamic area added to selected floor.');
    await refreshAll(token);
  }

  async function handleAddLocation(e: React.FormEvent) {
    e.preventDefault();
    if (!token || !selectedConfigFloorId || !selectedConfigAreaId || !newLocationName.trim()) return;
    await apiFetch('/api/v1/admin/locations', token, {
      method: 'POST',
      body: JSON.stringify({
        floorId: selectedConfigFloorId,
        areaId: selectedConfigAreaId,
        name: newLocationName.trim(),
      }),
    });
    setNewLocationName('');
    setBanner('Wing/Direction/Zone added under area.');
    await refreshAll(token);
  }

  async function handleAddCategory(e: React.FormEvent) {
    e.preventDefault();
    if (!token || !newCategoryName.trim()) return;
    await apiFetch('/api/v1/admin/categories', token, {
      method: 'POST',
      body: JSON.stringify({ name: newCategoryName.trim() }),
    });
    setNewCategoryName('');
    setBanner('Complaint category added.');
    await refreshAll(token);
  }

  async function handleAssignFloorArea(e: React.FormEvent) {
    e.preventDefault();
    if (!token || !assignEmpId || !assignFloorId || !assignAreaId) return;
    await apiFetch('/api/v1/admin/floor-assignments', token, {
      method: 'POST',
      body: JSON.stringify({
        employeeId: assignEmpId,
        floorId: assignFloorId,
        areaId: assignAreaId,
        replaceExisting: !allowMultipleAreas,
        reason: assignReason,
      }),
    });
    setAssignReason('');
    setBanner('Floor & area staff assignment updated and synced.');
    await refreshAll(token);
  }

  async function handleConfirmEmergencyUnlock(e: React.FormEvent) {
    e.preventDefault();
    if (!token || !unlockShiftId || !unlockReason.trim()) return;
    try {
      await apiFetch(`/api/v1/admin/shifts/${unlockShiftId}/emergency-unlock`, token, {
        method: 'POST',
        body: JSON.stringify({ reason: unlockReason.trim() }),
      });
      setUnlockShiftId(null);
      setUnlockReason('');
      setBanner('Emergency shift logout unlocked, audited, and staff notified.');
      await refreshAll(token);
    } catch (err) {
      setBanner((err as Error).message);
    }
  }

  async function handleReassignComplaint(e: React.FormEvent) {
    e.preventDefault();
    if (!token || !reassignComplaintId || !reassignTargetStaffId) return;
    await apiFetch(`/api/v1/admin/complaints/${reassignComplaintId}/reassign`, token, {
      method: 'POST',
      body: JSON.stringify({ newStaffId: reassignTargetStaffId, reason: reassignReason }),
    });
    setReassignComplaintId(null);
    setReassignReason('');
    setBanner('Complaint reassigned and audit history updated.');
    await refreshAll(token);
  }

  async function handleUpdateMovementSettings(e: React.FormEvent) {
    e.preventDefault();
    if (!token || !movementSettings) return;
    await apiFetch('/api/v1/admin/movement/settings', token, {
      method: 'PUT',
      body: JSON.stringify({
        isEnabled: movementSettings.is_enabled,
        inactivityThresholdMinutes: movementSettings.inactivity_threshold_minutes,
        locationToleranceMeters: movementSettings.location_tolerance_meters,
        monitoringStartHour: movementSettings.monitoring_start_hour,
        monitoringEndHour: movementSettings.monitoring_end_hour,
        checkFrequencySeconds: movementSettings.check_frequency_seconds,
        disabledFloors: movementSettings.disabled_floors || [],
        disabledStaffCodes: movementSettings.disabled_staff_codes || [],
      }),
    });
    setBanner('Movement monitoring policy updated (including floor and staff exclusions).');
    await refreshAll(token);
  }

  async function handleMovementAlertAction(alertId: string, action: 'ACKNOWLEDGE' | 'CHECKED' | 'ESCALATE', defaultNote: string) {
    if (!token) return;
    const remarks = window.prompt(`Add verification remarks for ${action}:`, defaultNote);
    if (remarks === null) return;
    await apiFetch(`/api/v1/movement/alerts/${alertId}/action`, token, {
      method: 'POST',
      body: JSON.stringify({ action, remarks: remarks.trim() || defaultNote }),
    });
    setBanner(`Movement alert updated to ${action}.`);
    await refreshAll(token);
  }

  const filteredComplaints = useMemo(() => {
    return complaints.filter((c) => {
      if (complaintFloorFilter !== 'ALL' && c.floor_name !== complaintFloorFilter) return false;
      if (complaintStatusFilter !== 'ALL' && c.status !== complaintStatusFilter) return false;
      if (
        complaintSearch.trim() &&
        !`${c.complaint_code} ${c.category} ${c.description} ${c.assigned_staff_code || ''}`
          .toLowerCase()
          .includes(complaintSearch.toLowerCase())
      ) {
        return false;
      }
      return true;
    });
  }, [complaints, complaintFloorFilter, complaintStatusFilter, complaintSearch]);

  const filteredAlerts = useMemo(() => {
    return movementAlerts.filter((a) => {
      if (movementFloorFilter !== 'ALL' && a.floor_name !== movementFloorFilter) return false;
      if (movementAreaFilter !== 'ALL' && a.area_name !== movementAreaFilter) return false;
      if (movementStatusFilter !== 'ALL' && a.status !== movementStatusFilter) return false;
      if (
        movementStaffSearch.trim() &&
        !`${a.employee_name} ${a.employee_code} ${a.alert_code} ${a.area_name}`
          .toLowerCase()
          .includes(movementStaffSearch.toLowerCase())
      ) {
        return false;
      }
      if (movementDateFilter.trim()) {
        const parsed = new Date(a.alert_created_at);
        if (Number.isNaN(parsed.getTime())) return false;
        const createdDate = parsed.toISOString().slice(0, 10);
        if (createdDate !== movementDateFilter.trim()) return false;
      }
      return true;
    });
  }, [
    movementAlerts,
    movementFloorFilter,
    movementAreaFilter,
    movementStatusFilter,
    movementStaffSearch,
    movementDateFilter,
  ]);

  const floorComplaintCounts = useMemo(() => {
    const map = new Map<string, number>();
    floors.filter((f) => f.is_active).forEach((f) => map.set(f.name, 0));
    complaints.forEach((c) => map.set(c.floor_name, (map.get(c.floor_name) || 0) + 1));
    return Array.from(map.entries());
  }, [floors, complaints]);

  if (authMode === 'CLOUD' && firebaseUser) {
    return (
      <FirebaseCloudAdminPortal
        user={firebaseUser}
        onSignedOut={() => setFirebaseUser(null)}
        onSwitchToServerMode={() => setAuthMode('SERVER')}
      />
    );
  }

  if (!token) {
    const firebaseReady = isFirebaseWebConfigured();
    const missingEnvKeys = getFirebaseMissingEnvKeys();

    return (
      <main className="min-h-screen bg-slate-950 text-slate-100 flex items-center justify-center p-6">
        <div className="w-full max-w-lg bg-slate-900 border border-slate-800 rounded-2xl p-8 space-y-6 shadow-2xl">
          <div>
            <p className="text-xs font-mono tracking-widest text-blue-400">
              KV WORKPLACE OPERATIONS • BACKEND WEBSITE
            </p>
            <h1 className="text-2xl font-bold mt-1">Admin Command Web Portal</h1>
            <p className="text-sm text-slate-400 mt-1">
              Manage live multi-phone Firestore sync across all Android devices or connect to your self-hosted Central SQL Server.
            </p>
          </div>

          <div className="grid grid-cols-2 gap-2 p-1 rounded-xl bg-slate-950 border border-slate-800">
            <button
              type="button"
              onClick={() => setAuthMode('CLOUD')}
              className={`rounded-lg py-2.5 px-3 text-xs font-semibold transition ${
                authMode === 'CLOUD'
                  ? 'bg-blue-600 text-white shadow'
                  : 'text-slate-400 hover:text-slate-200'
              }`}
            >
              Live Cloud Sync (Google)
            </button>
            <button
              type="button"
              onClick={() => setAuthMode('SERVER')}
              className={`rounded-lg py-2.5 px-3 text-xs font-semibold transition ${
                authMode === 'SERVER'
                  ? 'bg-blue-600 text-white shadow'
                  : 'text-slate-400 hover:text-slate-200'
              }`}
            >
              Central SQL Server
            </button>
          </div>

          {authMode === 'CLOUD' ? (
            <div className="space-y-4">
              <div className="rounded-xl bg-slate-950 border border-slate-800 p-4 space-y-2 text-xs text-slate-300">
                <p className="font-semibold text-blue-300">Direct Real-Time Sync With Android Phones</p>
                <p>
                  Sign in with Google to update Supervisors, Official Shift Mobiles, Company Festival Themes, Campus Geofence, Staff Directory, and Company Admin roles in real time.
                </p>
                <p className="font-mono text-[11px] text-slate-400 break-all">
                  Database: {DEFAULT_FIRESTORE_DATABASE_ID}
                </p>
              </div>

              {!firebaseReady ? (
                <div className="rounded-xl bg-amber-950/50 border border-amber-500/40 p-4 space-y-2 text-xs text-amber-200">
                  <p className="font-semibold">Firebase Web App Configuration Required</p>
                  <p>
                    Copy <code className="font-mono text-amber-100">admin-dashboard/.env.example</code> to{' '}
                    <code className="font-mono text-amber-100">admin-dashboard/.env.local</code> and add your Firebase Web App credentials:
                  </p>
                  <ul className="list-disc pl-5 font-mono text-[11px] space-y-1 text-amber-100">
                    {missingEnvKeys.map((key) => (
                      <li key={key}>{key}</li>
                    ))}
                  </ul>
                  <p className="text-amber-200/80">
                    Get these from Firebase Console → Project Settings → Your apps → Web app, then restart the web server.
                  </p>
                </div>
              ) : (
                <>
                  {cloudAuthError && <p className="text-sm text-rose-400">{cloudAuthError}</p>}
                  <button
                    type="button"
                    disabled={cloudSignInBusy || !firebaseAuthChecked}
                    onClick={handleGoogleCloudSignIn}
                    className="w-full rounded-xl bg-blue-600 hover:bg-blue-500 disabled:opacity-60 py-3 px-4 font-semibold text-sm transition flex items-center justify-center gap-2"
                  >
                    {cloudSignInBusy ? 'Signing in with Google...' : 'Sign In with Google (Live Cloud Admin)'}
                  </button>
                </>
              )}
            </div>
          ) : (
            <form onSubmit={handleAdminLogin} className="space-y-4">
              <input
                className="w-full rounded-xl bg-slate-950 border border-slate-700 px-4 py-3 text-sm"
                placeholder="Admin ID (e.g. admin)"
                value={adminId}
                onChange={(e) => setAdminId(e.target.value)}
                required
              />
              <input
                type="password"
                className="w-full rounded-xl bg-slate-950 border border-slate-700 px-4 py-3 text-sm"
                placeholder="Administrator Password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                required
              />
              {authError && <p className="text-sm text-rose-400">{authError}</p>}
              <button
                type="submit"
                className="w-full rounded-xl bg-blue-600 hover:bg-blue-500 py-3 font-semibold text-sm transition"
              >
                Sign In to Central SQL Server
              </button>
              <p className="text-[11px] text-slate-500 font-mono break-all">
                API Endpoint: {API_URL}
              </p>
            </form>
          )}
        </div>
      </main>
    );
  }

  const navGroups: Array<{ title: string; items: Array<{ id: AdminSection; label: string }> }> = [
    {
      title: 'Daily Operations',
      items: [
        { id: 'OVERVIEW', label: 'Simple Dashboard' },
        { id: 'CENTRAL_ECOSYSTEM', label: 'Zones, Mobiles & Shift Board' },
        ...(isSuperAdmin ? [{ id: 'ORGANIZATIONS' as AdminSection, label: 'Organizations (Super Admin)' }] : []),
        { id: 'AI_ASSISTANT', label: 'Admin AI Assistant' },
        { id: 'ORG_SHIFTS_ROSTER', label: 'Org, Shifts & Weekly Roster' },
        { id: 'PASSWORDS_RESET', label: 'Passwords & Data Reset' },
        { id: 'MASTER_STAFF', label: 'Master Staff Sheet (Excel)' },
        { id: 'ROSTERS', label: 'Daily Shift Rosters' },
        { id: 'COMPLAINTS', label: 'Complaints & SLA' },
        { id: 'SHIFTS', label: 'Shift Attendance & Unlocks' },
        { id: 'MOVEMENT', label: 'Movement Alerts' },
        { id: 'FEEDBACK', label: 'Feedback & Requests' },
      ],
    },
    {
      title: 'Staff & Building Setup',
      items: [
        { id: 'STAFF', label: 'Staff & Supervisors' },
        { id: 'LOCATIONS', label: 'Floors & Work Areas' },
        { id: 'FLOOR_ASSIGNMENTS', label: 'Floor Assignments' },
        { id: 'APP_UPDATES', label: 'App Updates' },
      ],
    },
  ];

  const areasForAssignFloor = areas.filter((a) => a.floor_id === assignFloorId && a.is_active);
  const areasForConfigFloor = areas.filter((a) => a.floor_id === selectedConfigFloorId);

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900 flex flex-col lg:flex-row">
      {/* Sidebar Navigation */}
      <aside className="lg:w-64 bg-slate-950 text-slate-100 flex-shrink-0">
        <div className="p-5 flex items-center justify-between border-b border-slate-800">
          <div>
            <p className="text-[11px] font-mono text-blue-400 tracking-widest">KV WORKPLACE</p>
            <h1 className="text-lg font-bold">Admin Portal</h1>
          </div>
          <button
            onClick={() => setMobileMenuOpen((v) => !v)}
            className="lg:hidden rounded-lg border border-slate-700 px-3 py-1.5 text-xs"
          >
            {mobileMenuOpen ? 'Close' : 'Menu'}
          </button>
        </div>
        <nav className={`${mobileMenuOpen ? 'block' : 'hidden'} lg:block p-3 space-y-4`}>
          {navGroups.map((group) => (
            <div key={group.title} className="space-y-1">
              <p className="px-3 text-[11px] font-semibold uppercase tracking-wider text-slate-500">
                {group.title}
              </p>
              {group.items.map((item) => (
                <button
                  key={item.id}
                  onClick={() => {
                    setSection(item.id);
                    setMobileMenuOpen(false);
                  }}
                  className={`w-full text-left px-3.5 py-2 rounded-xl text-sm font-medium transition ${
                    section === item.id
                      ? 'bg-blue-600 text-white'
                      : 'text-slate-300 hover:bg-slate-800'
                  }`}
                >
                  {item.label}
                </button>
              ))}
            </div>
          ))}

          {/* Restricted Developer Settings — STRICTLY SUPER ADMIN ONLY */}
          {isSuperAdmin && (
            <div className="pt-3 border-t border-slate-800 space-y-1">
              <button
                onClick={() => setShowDeveloperNav((v) => !v)}
                className="w-full text-left px-3 py-1.5 text-[11px] font-semibold uppercase tracking-wider text-slate-400 hover:text-slate-200 flex items-center justify-between"
              >
                <span>Super Admin Developer</span>
                <span>{showDeveloperNav ? '−' : '+'}</span>
              </button>
              {showDeveloperNav && (
                <button
                  onClick={() => {
                    setSection('SYSTEM_INFO');
                    setMobileMenuOpen(false);
                  }}
                  className={`w-full text-left px-3.5 py-2 rounded-xl text-xs font-medium transition ${
                    section === 'SYSTEM_INFO'
                      ? 'bg-blue-600 text-white'
                      : 'text-slate-400 hover:bg-slate-800'
                  }`}
                >
                  Developer Settings (Super Admin Only)
                </button>
              )}
            </div>
          )}

          <div className="pt-3 border-t border-slate-800 space-y-2">
            <button
              onClick={() => setAuthMode('CLOUD')}
              className="w-full rounded-xl bg-indigo-600/90 hover:bg-indigo-500 px-3.5 py-2 text-xs font-semibold text-white"
            >
              Switch to Live Cloud Sync
            </button>
            <button
              onClick={() => token && refreshAll(token)}
              className="w-full rounded-xl bg-slate-800 hover:bg-slate-700 px-3.5 py-2 text-xs font-semibold"
            >
              Refresh Data
            </button>
            <button
              onClick={() => setToken(null)}
              className="w-full rounded-xl border border-rose-500/40 text-rose-300 hover:bg-rose-950 px-3.5 py-2 text-xs font-semibold"
            >
              Sign Out
            </button>
          </div>
        </nav>
      </aside>

      {/* Main Content */}
      <main className="flex-1 p-5 lg:p-8 overflow-x-hidden space-y-6">
        {banner && (
          <div className="rounded-xl bg-blue-50 border border-blue-200 px-4 py-3 text-sm text-blue-900 flex items-center justify-between">
            <span>{banner}</span>
            <button onClick={() => setBanner(null)} className="text-xs font-semibold underline">
              Dismiss
            </button>
          </div>
        )}

        {/* 1. OVERVIEW */}
        {section === 'OVERVIEW' && summary && (
          <div className="space-y-6">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <h2 className="text-2xl font-bold">Operations Dashboard Overview</h2>
              <div className="flex gap-2">
                <button
                  onClick={() =>
                    downloadCsv(
                      'shift_attendance_report.csv',
                      ['Employee ID', 'Name', 'Floor', 'Status', 'Login UTC', 'Logout UTC', 'Emergency Unlocked'],
                      shifts.map((s) => [
                        s.employee_code,
                        s.employee_name,
                        s.floor_name,
                        s.status,
                        s.server_login_at,
                        s.server_logout_at || '',
                        s.emergency_unlocked ? 'YES' : 'NO',
                      ]),
                    )
                  }
                  className="rounded-xl bg-emerald-600 text-white px-4 py-2 text-xs font-semibold"
                >
                  Export Shifts CSV
                </button>
                <button
                  onClick={() =>
                    downloadCsv(
                      'complaints_sla_report.csv',
                      ['Complaint ID', 'Floor', 'Area', 'Location', 'Category', 'Priority', 'Status', 'Assigned Staff', 'Submitted UTC'],
                      complaints.map((c) => [
                        c.complaint_code,
                        c.floor_name,
                        c.area_name,
                        c.location_name,
                        c.category,
                        c.priority,
                        c.status,
                        c.assigned_staff_code || 'Unassigned',
                        c.submitted_at,
                      ]),
                    )
                  }
                  className="rounded-xl bg-blue-600 text-white px-4 py-2 text-xs font-semibold"
                >
                  Export Complaints CSV
                </button>
              </div>
            </div>

            <div className="grid grid-cols-2 sm:grid-cols-3 xl:grid-cols-5 gap-4">
              {[
                ['Total Employees', summary.total_employees, 'text-slate-900'],
                ['Supervisors', summary.total_supervisors, 'text-blue-700'],
                ['Active Staff', summary.active_staff, 'text-emerald-700'],
                ['Active Shifts', summary.active_shifts, 'text-emerald-600'],
                ['Completed Shifts', summary.completed_shifts, 'text-slate-700'],
                ['Total Complaints', summary.total_complaints, 'text-slate-900'],
                ['New / Submitted', summary.new_complaints, 'text-blue-600'],
                ['Pending / Assigned', summary.pending_complaints, 'text-amber-600'],
                ['In Progress', summary.in_progress_complaints, 'text-indigo-600'],
                ['Resolved', summary.resolved_complaints, 'text-emerald-700'],
                ['Start Overdue (>5m)', summary.start_overdue_complaints, 'text-rose-700'],
                ['Completion Overdue (>15m)', summary.completion_overdue_complaints, 'text-rose-700'],
                ['Emergency Unlocks', summary.emergency_unlocks, 'text-amber-700'],
                ['Unresolved Move Alerts', summary.unresolved_alerts, 'text-rose-600'],
              ].map(([label, val, color]) => (
                <div key={String(label)} className="bg-white rounded-2xl border border-slate-200 p-4">
                  <p className="text-[11px] font-mono text-slate-500 uppercase">{label}</p>
                  <p className={`text-2xl font-bold font-mono mt-1 ${color}`}>{val}</p>
                </div>
              ))}
            </div>

            {/* Floor-Wise Complaint Bar Chart */}
            <section className="bg-white rounded-2xl border border-slate-200 p-6">
              <h3 className="text-base font-semibold mb-4">Floor-Wise Complaint Distribution</h3>
              <div className="space-y-3">
                {floorComplaintCounts.map(([floorName, count]) => {
                  const maxVal = Math.max(1, ...floorComplaintCounts.map(([, c]) => c));
                  const pct = Math.round((count / maxVal) * 100);
                  return (
                    <div key={floorName} className="flex items-center gap-3 text-sm">
                      <span className="w-28 font-medium text-slate-700">{floorName}</span>
                      <div className="flex-1 h-4 bg-slate-100 rounded-full overflow-hidden">
                        <div className="h-full bg-blue-600 rounded-full" style={{ width: `${pct}%` }} />
                      </div>
                      <span className="w-10 text-right font-mono font-semibold">{count}</span>
                    </div>
                  );
                })}
              </div>
            </section>
          </div>
        )}

        {/* 2. STAFF MANAGEMENT */}
        {section === 'STAFF' && (
          <div className="space-y-6">
            <h2 className="text-2xl font-bold">Staff Management (Emp ID & Registered Mobile OTP)</h2>
            <form
              onSubmit={handleAddStaff}
              className="bg-white rounded-2xl border border-slate-200 p-5 grid grid-cols-1 md:grid-cols-6 gap-3"
            >
              <input
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                placeholder="Emp ID (e.g. EMP010)"
                value={newStaffCode}
                onChange={(e) => setNewStaffCode(e.target.value)}
                required
              />
              <input
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                placeholder="Full Name"
                value={newStaffName}
                onChange={(e) => setNewStaffName(e.target.value)}
                required
              />
              <input
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                placeholder="Registered Mobile Number"
                value={newStaffPhone}
                onChange={(e) => setNewStaffPhone(e.target.value)}
                required
              />
              <select
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={newStaffRole}
                onChange={(e) => setNewStaffRole(e.target.value as 'EMPLOYEE' | 'SUPERVISOR')}
              >
                <option value="EMPLOYEE">Staff</option>
                <option value="SUPERVISOR">Supervisor</option>
              </select>
              <select
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={newStaffFloor}
                onChange={(e) => setNewStaffFloor(e.target.value)}
              >
                {floors
                  .filter((f) => f.is_active)
                  .map((f) => (
                    <option key={f.id} value={f.name}>
                      {f.name}
                    </option>
                  ))}
              </select>
              <button
                type="submit"
                className="rounded-xl bg-blue-600 hover:bg-blue-500 text-white px-4 py-2 text-sm font-semibold"
              >
                Add Staff
              </button>
            </form>

            <div className="bg-white rounded-2xl border border-slate-200 p-5 overflow-x-auto">
              <table className="w-full text-sm text-left">
                <thead className="text-xs font-mono text-slate-500 border-b">
                  <tr>
                    <th className="py-2 pr-4">Emp ID</th>
                    <th className="py-2 pr-4">Full Name</th>
                    <th className="py-2 pr-4">Registered Phone</th>
                    <th className="py-2 pr-4">Role</th>
                    <th className="py-2 pr-4">Assigned Floor / Area</th>
                    <th className="py-2 pr-4">Shift</th>
                    <th className="py-2">Status & Action</th>
                  </tr>
                </thead>
                <tbody>
                  {staff.map((emp) => (
                    <tr key={emp.id} className="border-b last:border-0">
                      <td className="py-2.5 pr-4 font-mono font-semibold">{emp.employee_code}</td>
                      <td className="py-2.5 pr-4">{emp.full_name}</td>
                      <td className="py-2.5 pr-4 font-mono">{emp.contact_number}</td>
                      <td className="py-2.5 pr-4">{emp.role}</td>
                      <td className="py-2.5 pr-4">
                        {emp.assigned_floor_name} • {emp.assigned_area_name}
                      </td>
                      <td className="py-2.5 pr-4">
                        <span
                          className={`px-2 py-0.5 rounded-full text-xs font-medium ${
                            emp.current_shift_status === 'ACTIVE'
                              ? 'bg-emerald-50 text-emerald-700'
                              : 'bg-slate-100 text-slate-600'
                          }`}
                        >
                          {emp.current_shift_status === 'ACTIVE' ? 'Working' : 'Off Shift'}
                        </span>
                      </td>
                      <td className="py-2.5">
                        <button
                          onClick={() => handleToggleStaffActive(emp)}
                          className={`rounded-lg px-3 py-1 text-xs font-semibold ${
                            emp.is_active
                              ? 'bg-rose-50 text-rose-700 border border-rose-200'
                              : 'bg-emerald-50 text-emerald-700 border border-emerald-200'
                          }`}
                        >
                          {emp.is_active ? 'Deactivate' : 'Activate'}
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        )}

        {/* 3. DYNAMIC FLOOR -> AREA -> LOCATION & CATEGORIES */}
        {section === 'LOCATIONS' && (
          <div className="space-y-6">
            <h2 className="text-2xl font-bold">Dynamic Floor → Area → Location Configuration</h2>
            <div className="grid grid-cols-1 lg:grid-cols-3 gap-5">
              {/* Floors */}
              <section className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
                <h3 className="font-semibold">1. Floors</h3>
                <form onSubmit={handleAddFloor} className="flex gap-2">
                  <input
                    className="flex-1 rounded-xl border border-slate-300 px-3 py-2 text-sm"
                    placeholder="e.g. 8th Floor"
                    value={newFloorName}
                    onChange={(e) => setNewFloorName(e.target.value)}
                  />
                  <button className="rounded-xl bg-blue-600 text-white px-3 py-2 text-xs font-semibold">Add</button>
                </form>
                <div className="space-y-2 max-h-80 overflow-y-auto">
                  {floors.map((f) => (
                    <div
                      key={f.id}
                      className={`flex items-center justify-between p-2.5 rounded-xl border cursor-pointer ${
                        selectedConfigFloorId === f.id ? 'border-blue-500 bg-blue-50' : 'border-slate-200'
                      }`}
                      onClick={() => setSelectedConfigFloorId(f.id)}
                    >
                      <span className="text-sm font-medium">{f.name}</span>
                      <button
                        type="button"
                        onClick={async (ev) => {
                          ev.stopPropagation();
                          if (!token) return;
                          await apiFetch(`/api/v1/admin/floors/${f.id}`, token, {
                            method: 'PUT',
                            body: JSON.stringify({ isActive: !f.is_active }),
                          });
                          await refreshAll(token);
                        }}
                        className="text-xs px-2 py-0.5 rounded bg-slate-100"
                      >
                        {f.is_active ? 'Active' : 'Inactive'}
                      </button>
                    </div>
                  ))}
                </div>
              </section>

              {/* Areas */}
              <section className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
                <h3 className="font-semibold">2. Areas on Selected Floor</h3>
                <form onSubmit={handleAddArea} className="flex gap-2">
                  <input
                    className="flex-1 rounded-xl border border-slate-300 px-3 py-2 text-sm"
                    placeholder="e.g. Restroom, Pantry"
                    value={newAreaName}
                    onChange={(e) => setNewAreaName(e.target.value)}
                  />
                  <button className="rounded-xl bg-blue-600 text-white px-3 py-2 text-xs font-semibold">Add</button>
                </form>
                <div className="space-y-2 max-h-80 overflow-y-auto">
                  {areasForConfigFloor.map((a) => (
                    <div
                      key={a.id}
                      onClick={() => setSelectedConfigAreaId(a.id)}
                      className={`flex items-center justify-between p-2.5 rounded-xl border cursor-pointer ${
                        selectedConfigAreaId === a.id ? 'border-blue-500 bg-blue-50' : 'border-slate-200'
                      }`}
                    >
                      <span className="text-sm font-medium">{a.name}</span>
                      <button
                        type="button"
                        onClick={async (ev) => {
                          ev.stopPropagation();
                          if (!token) return;
                          await apiFetch(`/api/v1/admin/areas/${a.id}`, token, {
                            method: 'PUT',
                            body: JSON.stringify({ isActive: !a.is_active }),
                          });
                          await refreshAll(token);
                        }}
                        className="text-xs px-2 py-0.5 rounded bg-slate-100"
                      >
                        {a.is_active ? 'Active' : 'Inactive'}
                      </button>
                    </div>
                  ))}
                </div>
              </section>

              {/* Dependent Locations */}
              <section className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
                <h3 className="font-semibold">3. Wings / Directions / Zones</h3>
                <form onSubmit={handleAddLocation} className="flex gap-2">
                  <input
                    className="flex-1 rounded-xl border border-slate-300 px-3 py-2 text-sm"
                    placeholder="e.g. East Wing, Zone E"
                    value={newLocationName}
                    onChange={(e) => setNewLocationName(e.target.value)}
                  />
                  <button className="rounded-xl bg-blue-600 text-white px-3 py-2 text-xs font-semibold">Add</button>
                </form>
                <div className="space-y-2 max-h-80 overflow-y-auto">
                  {locations
                    .filter((l) => l.area_id === selectedConfigAreaId)
                    .map((l) => (
                      <div key={l.id} className="flex items-center justify-between p-2.5 rounded-xl border border-slate-200">
                        <span className="text-sm">{l.name}</span>
                        <button
                          type="button"
                          onClick={async () => {
                            if (!token) return;
                            await apiFetch(`/api/v1/admin/locations/${l.id}`, token, {
                              method: 'PUT',
                              body: JSON.stringify({ isActive: !l.is_active }),
                            });
                            await refreshAll(token);
                          }}
                          className="text-xs px-2 py-0.5 rounded bg-slate-100"
                        >
                          {l.is_active ? 'Active' : 'Inactive'}
                        </button>
                      </div>
                    ))}
                </div>
              </section>
            </div>

            {/* Complaint Categories */}
            <section className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
              <h3 className="font-semibold">Complaint Categories</h3>
              <form onSubmit={handleAddCategory} className="flex gap-2 max-w-md">
                <input
                  className="flex-1 rounded-xl border border-slate-300 px-3 py-2 text-sm"
                  placeholder="New Category (e.g. Carpentry)"
                  value={newCategoryName}
                  onChange={(e) => setNewCategoryName(e.target.value)}
                />
                <button className="rounded-xl bg-emerald-600 text-white px-4 py-2 text-xs font-semibold">Add</button>
              </form>
              <div className="flex flex-wrap gap-2">
                {categories.map((c) => (
                  <span key={c.id} className="px-3 py-1 rounded-full bg-slate-100 text-xs font-medium">
                    {c.name}
                  </span>
                ))}
              </div>
            </section>
          </div>
        )}

        {/* 4. FLOOR STAFF ASSIGNMENT */}
        {section === 'FLOOR_ASSIGNMENTS' && (
          <div className="space-y-6">
            <h2 className="text-2xl font-bold">FLOOR STAFF ASSIGNMENT (Floor → Area → Staff)</h2>
            <form
              onSubmit={handleAssignFloorArea}
              className="bg-white rounded-2xl border border-slate-200 p-5 grid grid-cols-1 md:grid-cols-5 gap-3"
            >
              <select
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={assignFloorId}
                onChange={(e) => {
                  setAssignFloorId(e.target.value);
                  setAssignAreaId('');
                }}
              >
                {floors
                  .filter((f) => f.is_active)
                  .map((f) => (
                    <option key={f.id} value={f.id}>
                      {f.name}
                    </option>
                  ))}
              </select>
              <select
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={assignAreaId}
                onChange={(e) => setAssignAreaId(e.target.value)}
                required
              >
                <option value="">Select Area</option>
                {areasForAssignFloor.map((a) => (
                  <option key={a.id} value={a.id}>
                    {a.name}
                  </option>
                ))}
              </select>
              <select
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={assignEmpId}
                onChange={(e) => setAssignEmpId(e.target.value)}
              >
                {staff
                  .filter((s) => s.role === 'EMPLOYEE')
                  .map((s) => (
                    <option key={s.id} value={s.id}>
                      {s.employee_code} — {s.full_name}
                    </option>
                  ))}
              </select>
              <input
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                placeholder="Reason (optional)"
                value={assignReason}
                onChange={(e) => setAssignReason(e.target.value)}
              />
              <button type="submit" className="rounded-xl bg-blue-600 text-white px-4 py-2 text-sm font-semibold">
                Assign / Transfer Staff
              </button>
              <label className="md:col-span-5 flex items-center gap-2 text-xs text-slate-600 pt-1">
                <input
                  type="checkbox"
                  checked={allowMultipleAreas}
                  onChange={(e) => setAllowMultipleAreas(e.target.checked)}
                />
                Allow multiple area assignments (keep staff member&apos;s existing floor/area assignments)
              </label>
            </form>

            <section className="bg-white rounded-2xl border border-slate-200 p-5 overflow-x-auto">
              <h3 className="font-semibold mb-3">Active Floor & Area Staff Assignments</h3>
              <table className="w-full text-sm text-left">
                <thead className="text-xs font-mono text-slate-500 border-b">
                  <tr>
                    <th className="py-2 pr-4">Floor</th>
                    <th className="py-2 pr-4">Area</th>
                    <th className="py-2 pr-4">Staff Member</th>
                    <th className="py-2 pr-4">Working Status</th>
                    <th className="py-2 pr-4">Assigned By</th>
                    <th className="py-2">Action</th>
                  </tr>
                </thead>
                <tbody>
                  {assignments.map((a) => {
                    const workStatus = a.working_status || 'Shift Not Started';
                    return (
                      <tr key={a.id} className="border-b last:border-0">
                        <td className="py-2.5 pr-4 font-medium">{a.floor_name}</td>
                        <td className="py-2.5 pr-4">{a.area_name}</td>
                        <td className="py-2.5 pr-4">
                          {a.employee_code} — {a.employee_name}
                        </td>
                        <td className="py-2.5 pr-4">
                          <span
                            className={`px-2 py-0.5 rounded-full text-xs font-semibold ${
                              workStatus === 'Working'
                                ? 'bg-emerald-50 text-emerald-700'
                                : workStatus === 'Inactive'
                                  ? 'bg-rose-50 text-rose-700'
                                  : 'bg-amber-50 text-amber-700'
                            }`}
                          >
                            {workStatus}
                          </span>
                        </td>
                        <td className="py-2.5 pr-4 font-mono text-xs">{a.assigned_by_code}</td>
                        <td className="py-2.5">
                          <button
                            onClick={async () => {
                              if (!token) return;
                              await apiFetch(`/api/v1/admin/floor-assignments/${a.id}`, token, { method: 'DELETE' });
                              await refreshAll(token);
                            }}
                            className="text-xs text-rose-600 font-semibold hover:underline"
                          >
                            Remove
                          </button>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </section>

            <section className="bg-white rounded-2xl border border-slate-200 p-5 overflow-x-auto">
              <h3 className="font-semibold mb-3">Assignment Transfer History (Audit Trail)</h3>
              <table className="w-full text-sm text-left">
                <thead className="text-xs font-mono text-slate-500 border-b">
                  <tr>
                    <th className="py-2 pr-4">Staff</th>
                    <th className="py-2 pr-4">Previous</th>
                    <th className="py-2 pr-4">New</th>
                    <th className="py-2 pr-4">Admin</th>
                    <th className="py-2 pr-4">Reason</th>
                    <th className="py-2">Timestamp</th>
                  </tr>
                </thead>
                <tbody>
                  {assignmentHistory.map((h) => (
                    <tr key={h.id} className="border-b last:border-0 text-xs">
                      <td className="py-2 pr-4 font-medium">
                        {h.employee_code} ({h.employee_name})
                      </td>
                      <td className="py-2 pr-4">
                        {h.previous_floor_name ? `${h.previous_floor_name} / ${h.previous_area_name}` : '—'}
                      </td>
                      <td className="py-2 pr-4">
                        {h.new_floor_name ? `${h.new_floor_name} / ${h.new_area_name}` : 'Removed'}
                      </td>
                      <td className="py-2 pr-4 font-mono">{h.changed_by_code}</td>
                      <td className="py-2 pr-4">{h.reason}</td>
                      <td className="py-2 font-mono">{new Date(h.changed_at).toLocaleString()}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </section>
          </div>
        )}

        {/* 5. SHIFTS & 9-HOUR EMERGENCY UNLOCK */}
        {section === 'SHIFTS' && (
          <div className="space-y-6">
            <h2 className="text-2xl font-bold">Shift Attendance & 9-Hour Emergency Unlock</h2>
            <section className="bg-white rounded-2xl border border-slate-200 p-5 overflow-x-auto">
              <table className="w-full text-sm text-left">
                <thead className="text-xs font-mono text-slate-500 border-b">
                  <tr>
                    <th className="py-2 pr-4">Staff</th>
                    <th className="py-2 pr-4">Floor / Area</th>
                    <th className="py-2 pr-4">Server Login</th>
                    <th className="py-2 pr-4">9h Unlock Eligibility</th>
                    <th className="py-2 pr-4">Status</th>
                    <th className="py-2">Emergency Unlock</th>
                  </tr>
                </thead>
                <tbody>
                  {shifts.map((s) => (
                    <tr key={s.id} className="border-b last:border-0">
                      <td className="py-2.5 pr-4 font-medium">
                        {s.employee_code} — {s.employee_name}
                      </td>
                      <td className="py-2.5 pr-4">
                        {s.floor_name} / {s.area_name}
                      </td>
                      <td className="py-2.5 pr-4 font-mono text-xs">{new Date(s.server_login_at).toLocaleString()}</td>
                      <td className="py-2.5 pr-4 font-mono text-xs">
                        {s.emergency_unlocked
                          ? 'Unlocked by Admin'
                          : (s.remaining_unlock_seconds || 0) > 0
                            ? `${formatDurationSeconds(s.remaining_unlock_seconds || 0)} left`
                            : 'Eligible (>= 9h)'}
                      </td>
                      <td className="py-2.5 pr-4">{s.status}</td>
                      <td className="py-2.5">
                        {s.status === 'ACTIVE' && !s.emergency_unlocked && (
                          <button
                            onClick={() => setUnlockShiftId(s.id)}
                            className="rounded-lg bg-amber-500 text-white px-3 py-1 text-xs font-semibold"
                          >
                            Emergency Unlock
                          </button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </section>

            {unlockShiftId && (
              <form
                onSubmit={handleConfirmEmergencyUnlock}
                className="bg-amber-50 border border-amber-300 rounded-2xl p-5 space-y-3 max-w-lg"
              >
                <h3 className="font-semibold text-amber-950">Confirm Authorized Emergency Shift Unlock</h3>
                <input
                  className="w-full rounded-xl border border-amber-300 bg-white px-3 py-2 text-sm"
                  placeholder="Enter mandatory emergency reason (e.g. Medical emergency)"
                  value={unlockReason}
                  onChange={(e) => setUnlockReason(e.target.value)}
                  required
                />
                <div className="flex gap-2">
                  <button type="submit" className="rounded-xl bg-amber-600 text-white px-4 py-2 text-xs font-semibold">
                    Confirm Emergency Unlock
                  </button>
                  <button
                    type="button"
                    onClick={() => setUnlockShiftId(null)}
                    className="rounded-xl border border-slate-300 px-4 py-2 text-xs"
                  >
                    Cancel
                  </button>
                </div>
              </form>
            )}

            <section className="bg-white rounded-2xl border border-slate-200 p-5">
              <h3 className="font-semibold mb-3">Permanent Emergency Unlock Audit History</h3>
              <ul className="space-y-2 text-xs">
                {emergencyUnlocks.map((u) => (
                  <li key={u.id} className="p-3 rounded-xl bg-slate-50 border border-slate-200">
                    <strong>{u.employee_code}</strong> ({u.employee_name}) unlocked by Admin <strong>{u.admin_code}</strong> — Reason: {u.reason} •{' '}
                    <span className="font-mono">{new Date(u.unlocked_at).toLocaleString()}</span>
                  </li>
                ))}
                {emergencyUnlocks.length === 0 && <li className="text-slate-500">No emergency unlocks recorded.</li>}
              </ul>
            </section>
          </div>
        )}

        {/* 6. COMPLAINT MANAGEMENT */}
        {section === 'COMPLAINTS' && (
          <div className="space-y-6">
            <h2 className="text-2xl font-bold">All-Floor Complaint Management (5m / 15m SLA)</h2>
            <div className="bg-white rounded-2xl border border-slate-200 p-4 flex flex-wrap gap-3">
              <input
                className="flex-1 min-w-[200px] rounded-xl border border-slate-300 px-3 py-2 text-sm"
                placeholder="Search Complaint ID, description, staff..."
                value={complaintSearch}
                onChange={(e) => setComplaintSearch(e.target.value)}
              />
              <select
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={complaintFloorFilter}
                onChange={(e) => setComplaintFloorFilter(e.target.value)}
              >
                <option value="ALL">All Floors</option>
                {floors.map((f) => (
                  <option key={f.id} value={f.name}>
                    {f.name}
                  </option>
                ))}
              </select>
              <select
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={complaintStatusFilter}
                onChange={(e) => setComplaintStatusFilter(e.target.value)}
              >
                <option value="ALL">All Statuses</option>
                {COMPLAINT_STATUSES.map((st) => (
                  <option key={st} value={st}>
                    {st}
                  </option>
                ))}
              </select>
            </div>

            <div className="bg-white rounded-2xl border border-slate-200 p-5 overflow-x-auto">
              <table className="w-full text-sm text-left">
                <thead className="text-xs font-mono text-slate-500 border-b">
                  <tr>
                    <th className="py-2 pr-4">ID</th>
                    <th className="py-2 pr-4">Floor → Area → Location</th>
                    <th className="py-2 pr-4">Issue</th>
                    <th className="py-2 pr-4">Staff</th>
                    <th className="py-2 pr-4">Status</th>
                    <th className="py-2 pr-4">Completion Photo</th>
                    <th className="py-2">Admin Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {filteredComplaints.map((c) => (
                    <tr key={c.id} className="border-b last:border-0">
                      <td className="py-2.5 pr-4 font-mono font-semibold">{c.complaint_code}</td>
                      <td className="py-2.5 pr-4">
                        {c.floor_name} → {c.area_name} → {c.location_name}
                      </td>
                      <td className="py-2.5 pr-4">
                        <div className="font-medium">
                          {c.category} ({c.priority})
                        </div>
                        <div className="text-xs text-slate-500">{c.description}</div>
                      </td>
                      <td className="py-2.5 pr-4">{c.assigned_staff_code || 'Unclaimed'}</td>
                      <td className="py-2.5 pr-4">
                        <span
                          className={`px-2 py-0.5 rounded-full text-xs font-semibold ${
                            c.status.includes('OVERDUE')
                              ? 'bg-rose-100 text-rose-700'
                              : c.status === 'RESOLVED'
                                ? 'bg-emerald-100 text-emerald-700'
                                : 'bg-blue-100 text-blue-700'
                          }`}
                        >
                          {c.status}
                        </span>
                      </td>
                      <td className="py-2.5 pr-4">
                        {c.completion_photo_url ? (
                          <a
                            href={`${API_URL}${c.completion_photo_url}`}
                            target="_blank"
                            rel="noreferrer"
                            className="text-xs text-blue-600 underline"
                          >
                            View Photo
                          </a>
                        ) : (
                          <span className="text-xs text-slate-400">Pending</span>
                        )}
                      </td>
                      <td className="py-2.5">
                        <button
                          onClick={() => setReassignComplaintId(c.id)}
                          className="rounded-lg border border-slate-300 px-2.5 py-1 text-xs font-semibold"
                        >
                          Reassign
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            {reassignComplaintId && (
              <form
                onSubmit={handleReassignComplaint}
                className="bg-blue-50 border border-blue-200 rounded-2xl p-5 space-y-3 max-w-lg"
              >
                <h3 className="font-semibold">Reassign Complaint to Staff Member</h3>
                <select
                  className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm"
                  value={reassignTargetStaffId}
                  onChange={(e) => setReassignTargetStaffId(e.target.value)}
                  required
                >
                  <option value="">Select Staff Member</option>
                  {staff
                    .filter((s) => s.role === 'EMPLOYEE' && s.is_active)
                    .map((s) => (
                      <option key={s.id} value={s.id}>
                        {s.employee_code} — {s.full_name} ({s.assigned_floor_name})
                      </option>
                    ))}
                </select>
                <input
                  className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm"
                  placeholder="Reassignment reason"
                  value={reassignReason}
                  onChange={(e) => setReassignReason(e.target.value)}
                  required
                />
                <div className="flex gap-2">
                  <button type="submit" className="rounded-xl bg-blue-600 text-white px-4 py-2 text-xs font-semibold">
                    Confirm Reassignment
                  </button>
                  <button
                    type="button"
                    onClick={() => setReassignComplaintId(null)}
                    className="rounded-xl border border-slate-300 px-4 py-2 text-xs"
                  >
                    Cancel
                  </button>
                </div>
              </form>
            )}
          </div>
        )}

        {/* 7. MOVEMENT MONITORING DASHBOARD, SETTINGS & ALERTS */}
        {section === 'MOVEMENT' && (
          <div className="space-y-6">
            <div>
              <h2 className="text-2xl font-bold">MOVEMENT MONITORING DASHBOARD & SETTINGS</h2>
              <p className="text-sm text-slate-500 mt-1">
                Privacy-preserving shift-only inactivity monitoring. Alerts notify supervisors for verification and never auto-end shifts.
              </p>
            </div>

            {/* 7 Movement Dashboard KPIs */}
            <div className="grid grid-cols-2 sm:grid-cols-4 xl:grid-cols-7 gap-3">
              {[
                [
                  'Active Monitored Staff',
                  movementSummary?.activeMonitoringStaff ?? summary?.active_shifts ?? 0,
                  'text-emerald-700',
                ],
                ['Total Alerts', movementSummary?.totalAlerts ?? movementAlerts.length, 'text-slate-900'],
                [
                  'Acknowledged',
                  movementSummary?.acknowledgedAlerts ?? movementAlerts.filter((a) => a.status === 'ACKNOWLEDGED').length,
                  'text-blue-700',
                ],
                [
                  'Unresolved',
                  movementSummary?.unresolvedAlerts ??
                    movementAlerts.filter((a) => ['MOVEMENT_ALERT', 'ACKNOWLEDGED', 'ESCALATED'].includes(a.status)).length,
                  'text-rose-700',
                ],
                [
                  'Movement Resumed',
                  movementSummary?.movementResumedAlerts ?? movementAlerts.filter((a) => a.status === 'MOVEMENT_RESUMED').length,
                  'text-teal-700',
                ],
                [
                  'Monitoring Unavailable',
                  movementSummary?.monitoringUnavailableCount ??
                    movementAlerts.filter((a) => a.status === 'MONITORING_UNAVAILABLE').length,
                  'text-amber-700',
                ],
                [
                  'Escalated',
                  movementSummary?.escalatedAlerts ?? movementAlerts.filter((a) => a.status === 'ESCALATED').length,
                  'text-rose-600',
                ],
              ].map(([label, val, color]) => (
                <div key={String(label)} className="bg-white rounded-2xl border border-slate-200 p-4">
                  <p className="text-[10px] font-mono text-slate-500 uppercase">{label}</p>
                  <p className={`text-2xl font-bold font-mono mt-1 ${color}`}>{val}</p>
                </div>
              ))}
            </div>

            {movementSettings && (
              <form
                onSubmit={handleUpdateMovementSettings}
                className="bg-white rounded-2xl border border-slate-200 p-5 space-y-4"
              >
                <div className="grid grid-cols-1 md:grid-cols-5 gap-4 items-end">
                  <label className="flex items-center gap-2 text-sm font-semibold">
                    <input
                      type="checkbox"
                      checked={movementSettings.is_enabled}
                      onChange={(e) =>
                        setMovementSettings({ ...movementSettings, is_enabled: e.target.checked })
                      }
                    />
                    Enable Monitoring
                  </label>
                  <label className="text-xs font-medium text-slate-600">
                    Inactivity Threshold (Min, Default 15)
                    <input
                      type="number"
                      min={3}
                      max={120}
                      className="mt-1 w-full rounded-xl border border-slate-300 px-3 py-2 text-sm text-slate-900"
                      value={movementSettings.inactivity_threshold_minutes}
                      onChange={(e) =>
                        setMovementSettings({
                          ...movementSettings,
                          inactivity_threshold_minutes: Number(e.target.value) || 15,
                        })
                      }
                    />
                  </label>
                  <label className="text-xs font-medium text-slate-600">
                    Location Tolerance (m)
                    <input
                      type="number"
                      min={5}
                      max={100}
                      className="mt-1 w-full rounded-xl border border-slate-300 px-3 py-2 text-sm text-slate-900"
                      value={movementSettings.location_tolerance_meters}
                      onChange={(e) =>
                        setMovementSettings({
                          ...movementSettings,
                          location_tolerance_meters: Number(e.target.value) || 15,
                        })
                      }
                    />
                  </label>
                  <label className="text-xs font-medium text-slate-600">
                    Check Frequency (sec)
                    <input
                      type="number"
                      min={15}
                      max={300}
                      className="mt-1 w-full rounded-xl border border-slate-300 px-3 py-2 text-sm text-slate-900"
                      value={movementSettings.check_frequency_seconds}
                      onChange={(e) =>
                        setMovementSettings({
                          ...movementSettings,
                          check_frequency_seconds: Number(e.target.value) || 60,
                        })
                      }
                    />
                  </label>
                  <label className="text-xs font-medium text-slate-600">
                    Working Hours (Start – End, 24h)
                    <div className="mt-1 flex gap-2">
                      <input
                        type="number"
                        min={0}
                        max={23}
                        className="w-1/2 rounded-xl border border-slate-300 px-3 py-2 text-sm text-slate-900"
                        value={movementSettings.monitoring_start_hour}
                        onChange={(e) =>
                          setMovementSettings({
                            ...movementSettings,
                            monitoring_start_hour: Number(e.target.value),
                          })
                        }
                      />
                      <input
                        type="number"
                        min={0}
                        max={23}
                        className="w-1/2 rounded-xl border border-slate-300 px-3 py-2 text-sm text-slate-900"
                        value={movementSettings.monitoring_end_hour}
                        onChange={(e) =>
                          setMovementSettings({
                            ...movementSettings,
                            monitoring_end_hour: Number(e.target.value),
                          })
                        }
                      />
                    </div>
                  </label>
                </div>

                {/* Per-Floor Enable/Disable Monitoring Toggles */}
                <div className="space-y-1.5">
                  <p className="text-xs font-semibold text-slate-600">
                    Per-Floor Monitoring (Blue = Enabled, Slate = Disabled)
                  </p>
                  <div className="flex flex-wrap gap-2">
                    {floors
                      .filter((f) => f.is_active)
                      .map((f) => {
                        const disabledList = movementSettings.disabled_floors || [];
                        const isDisabled = disabledList.some((x) => x.toLowerCase() === f.name.toLowerCase());
                        return (
                          <button
                            type="button"
                            key={f.id}
                            onClick={() => {
                              const next = isDisabled
                                ? disabledList.filter((x) => x.toLowerCase() !== f.name.toLowerCase())
                                : [...disabledList, f.name];
                              setMovementSettings({ ...movementSettings, disabled_floors: next });
                            }}
                            className={`px-3 py-1.5 rounded-full text-xs font-semibold border transition ${
                              isDisabled
                                ? 'bg-slate-100 text-slate-500 border-slate-300'
                                : 'bg-blue-50 text-blue-700 border-blue-300'
                            }`}
                          >
                            {f.name} {isDisabled ? '(Off)' : '(On)'}
                          </button>
                        );
                      })}
                  </div>
                </div>

                {/* Per-Staff Enable/Disable Monitoring Toggles */}
                <div className="space-y-1.5">
                  <p className="text-xs font-semibold text-slate-600">
                    Per-Staff Monitoring (Emerald = Enabled, Slate = Excluded)
                  </p>
                  <div className="flex flex-wrap gap-2">
                    {staff
                      .filter((s) => s.role === 'EMPLOYEE' && s.is_active)
                      .map((s) => {
                        const disabledCodes = movementSettings.disabled_staff_codes || [];
                        const isDisabled = disabledCodes.some(
                          (x) => x.toUpperCase() === s.employee_code.toUpperCase(),
                        );
                        return (
                          <button
                            type="button"
                            key={s.id}
                            onClick={() => {
                              const next = isDisabled
                                ? disabledCodes.filter((x) => x.toUpperCase() !== s.employee_code.toUpperCase())
                                : [...disabledCodes, s.employee_code];
                              setMovementSettings({ ...movementSettings, disabled_staff_codes: next });
                            }}
                            className={`px-3 py-1.5 rounded-full text-xs font-semibold border transition ${
                              isDisabled
                                ? 'bg-slate-100 text-slate-500 border-slate-300'
                                : 'bg-emerald-50 text-emerald-700 border-emerald-300'
                            }`}
                          >
                            {s.employee_code} ({s.full_name}) {isDisabled ? 'Off' : 'On'}
                          </button>
                        );
                      })}
                  </div>
                </div>

                <div className="flex flex-wrap items-center justify-between gap-3 pt-1">
                  <span className="text-xs text-slate-500">
                    Alert Recipients: Floor Supervisors &amp; Admin • Active during staff shift &amp; working hours only.
                  </span>
                  <button
                    type="submit"
                    className="rounded-xl bg-blue-600 hover:bg-blue-500 text-white px-5 py-2.5 text-sm font-semibold"
                  >
                    Save Movement Monitoring Policy
                  </button>
                </div>
              </form>
            )}

            {/* Multi-Axis Filters: Floor, Area, Staff, Date, Status */}
            <div className="bg-white rounded-2xl border border-slate-200 p-4 flex flex-wrap gap-3">
              <input
                className="flex-1 min-w-[200px] rounded-xl border border-slate-300 px-3 py-2 text-sm"
                placeholder="Search Staff Name, Staff ID, Area, or Alert ID..."
                value={movementStaffSearch}
                onChange={(e) => setMovementStaffSearch(e.target.value)}
              />
              <select
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={movementFloorFilter}
                onChange={(e) => setMovementFloorFilter(e.target.value)}
              >
                <option value="ALL">All Floors</option>
                {floors.map((f) => (
                  <option key={f.id} value={f.name}>
                    {f.name}
                  </option>
                ))}
              </select>
              <select
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={movementAreaFilter}
                onChange={(e) => setMovementAreaFilter(e.target.value)}
              >
                <option value="ALL">All Areas</option>
                {Array.from(new Set(areas.map((a) => a.name))).map((areaName) => (
                  <option key={areaName} value={areaName}>
                    {areaName}
                  </option>
                ))}
              </select>
              <input
                type="date"
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={movementDateFilter}
                onChange={(e) => setMovementDateFilter(e.target.value)}
              />
              <select
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                value={movementStatusFilter}
                onChange={(e) => setMovementStatusFilter(e.target.value)}
              >
                <option value="ALL">All Alert Statuses</option>
                <option value="MOVEMENT_ALERT">Movement Alert</option>
                <option value="ACKNOWLEDGED">Acknowledged</option>
                <option value="CHECKED">Checked</option>
                <option value="MOVEMENT_RESUMED">Movement Resumed</option>
                <option value="ESCALATED">Escalated</option>
                <option value="MONITORING_UNAVAILABLE">Monitoring Unavailable</option>
              </select>
            </div>

            <div className="bg-white rounded-2xl border border-slate-200 p-5 overflow-x-auto">
              <table className="w-full text-sm text-left">
                <thead className="text-xs font-mono text-slate-500 border-b">
                  <tr>
                    <th className="py-2 pr-4">Alert ID</th>
                    <th className="py-2 pr-4">Staff</th>
                    <th className="py-2 pr-4">Floor / Area</th>
                    <th className="py-2 pr-4">Last Movement &amp; Created</th>
                    <th className="py-2 pr-4">No Movement</th>
                    <th className="py-2 pr-4">Status &amp; Data</th>
                    <th className="py-2 pr-4">Remarks</th>
                    <th className="py-2">Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {filteredAlerts.map((a) => (
                    <tr key={a.id} className="border-b last:border-0">
                      <td className="py-2.5 pr-4 font-mono font-semibold">{a.alert_code}</td>
                      <td className="py-2.5 pr-4">
                        <div className="font-medium">{a.employee_name}</div>
                        <div className="text-xs font-mono text-slate-500">{a.employee_code}</div>
                      </td>
                      <td className="py-2.5 pr-4">
                        {a.floor_name} • {a.area_name}
                      </td>
                      <td className="py-2.5 pr-4 font-mono text-xs text-slate-600">
                        <div>Last: {new Date(a.last_movement_at).toLocaleTimeString()}</div>
                        <div>Alert: {new Date(a.alert_created_at).toLocaleString()}</div>
                      </td>
                      <td className="py-2.5 pr-4 font-mono font-semibold">{a.inactivity_minutes} min</td>
                      <td className="py-2.5 pr-4">
                        <div className="font-semibold">{a.status}</div>
                        <div className="text-[11px] text-slate-500">
                          Data: {a.data_availability || 'AVAILABLE'}
                          {a.acknowledged_by_code ? ` • By ${a.acknowledged_by_code}` : ''}
                        </div>
                      </td>
                      <td className="py-2.5 pr-4 text-xs text-slate-600">{a.remarks || '—'}</td>
                      <td className="py-2.5">
                        <div className="flex flex-wrap gap-1.5">
                          <button
                            onClick={() =>
                              void handleMovementAlertAction(a.id, 'ACKNOWLEDGE', 'Acknowledged by Admin')
                            }
                            className="rounded-lg border border-blue-300 text-blue-700 px-2 py-1 text-xs font-semibold"
                          >
                            Ack
                          </button>
                          <button
                            onClick={() =>
                              void handleMovementAlertAction(a.id, 'CHECKED', 'Verified by Admin')
                            }
                            className="rounded-lg bg-emerald-600 text-white px-2 py-1 text-xs font-semibold"
                          >
                            Checked
                          </button>
                          <button
                            onClick={() =>
                              void handleMovementAlertAction(a.id, 'ESCALATE', 'Escalated for review')
                            }
                            className="rounded-lg border border-rose-300 text-rose-700 px-2 py-1 text-xs font-semibold"
                          >
                            Escalate
                          </button>
                        </div>
                      </td>
                    </tr>
                  ))}
                  {filteredAlerts.length === 0 && (
                    <tr>
                      <td colSpan={8} className="py-6 text-center text-slate-500">
                        No movement alerts matching the selected filters.
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>
          </div>
        )}

        {/* 8. APP VERSION & UPDATE MANAGEMENT */}
        {section === 'APP_UPDATES' && token && (
          <AdminAppUpdatesPanel
            versions={appVersions}
            installedDevices={installedDevices}
            onCreateVersion={async (payload) => {
              await apiFetch('/api/v1/admin/app-versions', token, {
                method: 'POST',
                body: JSON.stringify(payload),
              });
              setBanner('App version record saved.');
              await refreshAll(token);
            }}
            onPublishVersion={async (id) => {
              await apiFetch(`/api/v1/admin/app-versions/${id}/publish`, token, { method: 'POST' });
              setBanner('Update notice published to mobile clients.');
              await refreshAll(token);
            }}
            onWithdrawVersion={async (id) => {
              await apiFetch(`/api/v1/admin/app-versions/${id}/withdraw`, token, { method: 'POST' });
              setBanner('Update notice withdrawn.');
              await refreshAll(token);
            }}
          />
        )}

        {/* MASTER STAFF SHEET (EXCEL IMPORT & EXPORT) */}
        {section === 'MASTER_STAFF' && token && (
          <AdminMasterStaffPanel
            importHistory={importHistory}
            onDownloadTemplate={() => apiFetch('/api/v1/admin/master-staff/template', token)}
            onExportExisting={() => apiFetch('/api/v1/admin/master-staff/export', token)}
            onPreviewImport={(fileName, csvContent) =>
              apiFetch('/api/v1/admin/master-staff/import/preview', token, {
                method: 'POST',
                body: JSON.stringify({ fileName, csvContent }),
              })
            }
            onConfirmImport={async (fileName, csvContent) => {
              await apiFetch('/api/v1/admin/master-staff/import/confirm', token, {
                method: 'POST',
                body: JSON.stringify({ fileName, csvContent }),
              });
              setBanner('Master Staff Sheet synced across Admin, Supervisor, and Staff portals.');
              await refreshAll(token);
            }}
          />
        )}

        {/* DAILY SHIFT ROSTERS MONITOR */}
        {section === 'ROSTERS' && token && (
          <AdminShiftRosterMonitorPanel rosters={dailyRosters} />
        )}

        {/* FEEDBACK & CHANGE REQUESTS HUB */}
        {section === 'FEEDBACK' && token && (
          <AdminFeedbackHubPanel
            feedbackList={feedbackList}
            onSubmitFeedback={async (payload) => {
              await apiFetch('/api/v1/feedback', token, {
                method: 'POST',
                body: JSON.stringify(payload),
              });
              setBanner('Feedback request submitted to Backend Team.');
              await refreshAll(token);
            }}
            onRespondFeedback={async (id, status, backendTeamResponse) => {
              await apiFetch(`/api/v1/feedback/${id}`, token, {
                method: 'PUT',
                body: JSON.stringify({ status, backendTeamResponse }),
              });
              setBanner('Feedback ticket updated.');
              await refreshAll(token);
            }}
          />
        )}

        {section === 'CENTRAL_ECOSYSTEM' && token && (
          <AdminCentralEcosystemPanel
            token={token}
            isSuperAdmin={isSuperAdmin}
            apiFetch={apiFetch}
            onBanner={setBanner}
          />
        )}

        {section === 'ORGANIZATIONS' && token && isSuperAdmin && (
          <AdminOrgManagementPanel
            token={token}
            apiBaseUrl={API_URL}
            apiFetch={apiFetch}
            onBanner={setBanner}
          />
        )}

        {section === 'AI_ASSISTANT' && token && (
          <AdminAiChatbotPanel token={token} apiFetch={apiFetch} onBanner={setBanner} />
        )}

        {section === 'ORG_SHIFTS_ROSTER' && token && (
          <AdminOrgShiftsAndWeeklyRosterPanel token={token} apiFetch={apiFetch} onBanner={setBanner} />
        )}

        {section === 'PASSWORDS_RESET' && token && (
          <AdminPasswordAndDataResetPanel token={token} apiFetch={apiFetch} onBanner={setBanner} />
        )}

        {/* 9. PROTECTED DEVELOPER SETTINGS & SYSTEM INFO — STRICTLY SUPER ADMIN ONLY */}
        {section === 'SYSTEM_INFO' && token && isSuperAdmin && (
          <AdminSystemInfoPanel
            systemInfo={systemInfo}
            onRefreshSystemInfo={async () => {
              const info = await apiFetch('/api/v1/admin/system-info', token);
              setSystemInfo(info);
              setBanner('Refreshed live backend health & system version.');
            }}
            onRecordDeployment={async (payload) => {
              await apiFetch('/api/v1/admin/deployments', token, {
                method: 'POST',
                body: JSON.stringify(payload),
              });
              setBanner('Deployment record logged.');
              await refreshAll(token);
            }}
            onRollbackDeployment={async (deploymentId, reason) => {
              await apiFetch(`/api/v1/admin/deployments/${deploymentId}/rollback`, token, {
                method: 'POST',
                body: JSON.stringify({ reason }),
              });
              setBanner('Rollback recorded cleanly with data preserved.');
              await refreshAll(token);
            }}
          />
        )}
      </main>
    </div>
  );
}
