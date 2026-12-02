'use client';

import React, { useEffect, useMemo, useState } from 'react';
import { User } from 'firebase/auth';
import {
  doc,
  getDoc,
  onSnapshot,
  serverTimestamp,
  setDoc,
  updateDoc,
} from 'firebase/firestore';
import {
  DEFAULT_FIRESTORE_DATABASE_ID,
  getFirebaseServices,
  signOutFirebase,
} from './firebaseClient';

export interface CloudSupervisorRecord {
  id: string;
  companyId: string;
  fullName: string;
  roleTitle: string;
  department: string;
  phoneNumber: string;
  shiftType: 'PRESENT_SHIFT' | 'STAFF_SHIFT' | 'NEXT_SHIFT';
  shiftWindow: string;
  active: boolean;
  updatedAtMillis: number;
  contactType: 'SUPERVISOR' | 'SHIFT_MOBILE';
  supervisorGender: 'MALE' | 'FEMALE' | 'ALL';
  shiftName: string;
  priorityOrder: number;
  operationalPurpose: string;
}

export interface CloudThemeState {
  companyId: string;
  companyName: string;
  activeMode: 'DUTY' | 'FESTIVAL';
  supervisorDutyPhotoAccess: boolean;
  festivalEventTitle: string;
  festivalThemeKey: string;
  updatedByCode: string;
  updatedByName: string;
}

export interface CloudGeofenceState {
  companyId: string;
  siteId: string;
  name: string;
  address: string;
  latitude: number;
  longitude: number;
  radiusMeters: number;
  active: boolean;
  maxAccuracyMeters: number;
  blockMockLocations: boolean;
  enforceOnShiftLogin: boolean;
}

export interface CloudDirectoryRecord {
  id: string;
  employeeCode: string;
  fullName: string;
  department: string;
  designation: string;
  shiftName: string;
  shiftStartHour: number;
  shiftStartMinute: number;
  shiftEndHour: number;
  shiftEndMinute: number;
  role: string;
  active: boolean;
  companyId: string;
  companyName: string;
  gender: string;
  buildingName: string;
  assignedFloorName: string;
  assignedAreaName: string;
  assignedSupervisorCode: string;
  assignedSupervisorPhone: string;
  contactNumber: string;
  reportingSupervisor: string;
}

type CloudTab = 'SUPERVISORS' | 'THEME' | 'GEOFENCE' | 'DIRECTORY' | 'COMPANIES';

const BOOTSTRAPPED_SUPER_ADMIN_EMAIL = 'vineethkv563@gmail.com';

function sanitizeId(raw: string, fallback = 'comp-carelon'): string {
  const cleaned = (raw || '').trim().replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 120);
  return cleaned || fallback;
}

function normalizeCode(raw: string, fallback = 'CARELONDTSS'): string {
  const cleaned = (raw || '').trim().toUpperCase().replace(/[^A-Z0-9_-]/g, '').slice(0, 40);
  return cleaned || fallback;
}

function exportDirectoryCsv(companyId: string, rows: CloudDirectoryRecord[]) {
  const headers = [
    'employeeCode',
    'fullName',
    'role',
    'department',
    'designation',
    'shiftName',
    'assignedFloorName',
    'assignedAreaName',
    'contactNumber',
    'active',
  ];
  const esc = (v: unknown) => `"${String(v ?? '').replace(/"/g, '""')}"`;
  const lines = [
    headers.join(','),
    ...rows.map((r) =>
      [
        r.employeeCode,
        r.fullName,
        r.role,
        r.department,
        r.designation,
        r.shiftName,
        r.assignedFloorName,
        r.assignedAreaName,
        r.contactNumber,
        r.active ? 'ACTIVE' : 'INACTIVE',
      ]
        .map(esc)
        .join(','),
    ),
  ];
  const blob = new Blob([lines.join('\n')], { type: 'text/csv;charset=utf-8;' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = `kv_workplace_${companyId}_directory.csv`;
  a.click();
  URL.revokeObjectURL(url);
}

interface Props {
  user: User;
  onSignedOut: () => void;
  onSwitchToServerMode: () => void;
}

export function FirebaseCloudAdminPortal({
  user,
  onSignedOut,
  onSwitchToServerMode,
}: Props) {
  const services = useMemo(() => getFirebaseServices(), []);
  const isSuperAdmin =
    Boolean(user.emailVerified) &&
    (user.email || '').toLowerCase() === BOOTSTRAPPED_SUPER_ADMIN_EMAIL;

  const [activeTab, setActiveTab] = useState<CloudTab>('SUPERVISORS');
  const [companyId, setCompanyId] = useState('comp-carelon');
  const [companyCode, setCompanyCode] = useState('CARELONDTSS');
  const [companyName, setCompanyName] = useState('Carelon');
  const [companyStatus, setCompanyStatus] = useState<'ACTIVE' | 'INACTIVE' | 'SUSPENDED'>('ACTIVE');
  const [workspaceReady, setWorkspaceReady] = useState(false);
  const [canWrite, setCanWrite] = useState(isSuperAdmin);
  const [banner, setBanner] = useState<string | null>(null);
  const [errorBanner, setErrorBanner] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  // Live Firestore synced states
  const [supervisors, setSupervisors] = useState<CloudSupervisorRecord[]>([]);
  const [supervisorRevision, setSupervisorRevision] = useState(0);
  const [supervisorsDocExists, setSupervisorsDocExists] = useState(false);
  const [contactFilter, setContactFilter] = useState<'ALL' | 'SHIFT_MOBILE' | 'SUPERVISOR'>('ALL');

  const [themeState, setThemeState] = useState<CloudThemeState>({
    companyId: 'comp-carelon',
    companyName: 'Carelon',
    activeMode: 'DUTY',
    supervisorDutyPhotoAccess: false,
    festivalEventTitle: '',
    festivalThemeKey: 'DEFAULT',
    updatedByCode: 'WEB_ADMIN',
    updatedByName: user.displayName || user.email || 'Web Admin',
  });
  const [themeDocExists, setThemeDocExists] = useState(false);

  const [geofenceState, setGeofenceState] = useState<CloudGeofenceState>({
    companyId: 'comp-carelon',
    siteId: 'site-carelon',
    name: 'Carelon Authorized Campus',
    address: 'Carelon Global Solutions Campus',
    latitude: 17.4486,
    longitude: 78.3908,
    radiusMeters: 300,
    active: true,
    maxAccuracyMeters: 85,
    blockMockLocations: true,
    enforceOnShiftLogin: true,
  });
  const [geofenceDocExists, setGeofenceDocExists] = useState(false);

  const [directoryRecords, setDirectoryRecords] = useState<CloudDirectoryRecord[]>([]);
  const [directoryRevision, setDirectoryRevision] = useState(0);
  const [directoryDocExists, setDirectoryDocExists] = useState(false);
  const [directorySearch, setDirectorySearch] = useState('');

  // Supervisor / Shift Mobile editor form
  const [editingId, setEditingId] = useState<string | null>(null);
  const [formContactType, setFormContactType] = useState<'SUPERVISOR' | 'SHIFT_MOBILE'>('SUPERVISOR');
  const [formName, setFormName] = useState('');
  const [formPhone, setFormPhone] = useState('');
  const [formRoleTitle, setFormRoleTitle] = useState('Floor Duty Supervisor');
  const [formDepartment, setFormDepartment] = useState('Operations');
  const [formShiftName, setFormShiftName] = useState('Morning Shift');
  const [formShiftType, setFormShiftType] = useState<'PRESENT_SHIFT' | 'STAFF_SHIFT' | 'NEXT_SHIFT'>('PRESENT_SHIFT');
  const [formShiftWindow, setFormShiftWindow] = useState('06:00 – 14:00');
  const [formGender, setFormGender] = useState<'MALE' | 'FEMALE' | 'ALL'>('MALE');
  const [formPriority, setFormPriority] = useState(1);
  const [formPurpose, setFormPurpose] = useState('Primary Shift Operations');

  // Company lookup / creation forms
  const [lookupCodeInput, setLookupCodeInput] = useState('CARELONDTSS');
  const [newCompId, setNewCompId] = useState('');
  const [newCompName, setNewCompName] = useState('');
  const [newCompCode, setNewCompCode] = useState('');
  const [grantMemberUid, setGrantMemberUid] = useState('');
  const [grantMemberRole, setGrantMemberRole] = useState<'ADMIN' | 'MEMBER'>('ADMIN');

  // Directory quick-add form
  const [dirCode, setDirCode] = useState('');
  const [dirName, setDirName] = useState('');
  const [dirRole, setDirRole] = useState<'EMPLOYEE' | 'SUPERVISOR' | 'ADMIN'>('EMPLOYEE');
  const [dirDept, setDirDept] = useState('Housekeeping');
  const [dirPhone, setDirPhone] = useState('');
  const [dirFloor, setDirFloor] = useState('1st Floor');
  const [dirShift, setDirShift] = useState('Morning Shift');

  // Ensure workspace + membership exist before subscribing so Firestore rules allow reads & writes cleanly
  useEffect(() => {
    if (!services) return;
    let cancelled = false;
    const cid = sanitizeId(companyId);
    const ccode = normalizeCode(companyCode);
    const cname = companyName.trim() || 'Carelon';

    async function bootstrapWorkspace() {
      setWorkspaceReady(false);
      setErrorBanner(null);
      try {
        const db = services!.db;
        const userRef = doc(db, 'users', user.uid);
        const userSnap = await getDoc(userRef);
        const displayName = (user.displayName || user.email || 'KV Admin').slice(0, 120);
        if (!userSnap.exists()) {
          await setDoc(userRef, {
            userId: user.uid,
            displayName,
            activeCompanyId: cid,
            activeCompanyCode: ccode,
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
          });
        } else {
          await updateDoc(userRef, {
            displayName,
            activeCompanyId: cid,
            activeCompanyCode: ccode,
            updatedAt: serverTimestamp(),
          });
        }

        const companyRef = doc(db, 'companies', cid);
        let companyExists = false;
        let ownerUid = '';
        try {
          const compSnap = await getDoc(companyRef);
          if (compSnap.exists()) {
            companyExists = true;
            const d = compSnap.data();
            ownerUid = String(d.ownerUid || '');
            if (!cancelled) {
              setCompanyName(String(d.companyName || cname));
              setCompanyCode(String(d.companyCode || ccode));
              const st = String(d.companyStatus || 'ACTIVE');
              if (st === 'ACTIVE' || st === 'INACTIVE' || st === 'SUSPENDED') {
                setCompanyStatus(st);
              }
            }
          }
        } catch {
          // Not yet a member; try joining by companyCode below
        }

        if (!companyExists) {
          const codeSnap = await getDoc(doc(db, 'company_codes', ccode));
          if (codeSnap.exists()) {
            companyExists = true;
            ownerUid = String(codeSnap.data().ownerUid || '');
          }
        }

        if (!companyExists) {
          await setDoc(companyRef, {
            companyCode: ccode,
            companyName: cname,
            companyStatus: 'ACTIVE',
            ownerUid: user.uid,
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
          });
          await setDoc(doc(db, 'company_codes', ccode), {
            companyId: cid,
            companyName: cname,
            companyStatus: 'ACTIVE',
            ownerUid: user.uid,
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
          });
          ownerUid = user.uid;
        }

        const memberRef = doc(db, 'companies', cid, 'members', user.uid);
        const memberSnap = await getDoc(memberRef);
        let syncRole: 'ADMIN' | 'MEMBER' = isSuperAdmin || ownerUid === user.uid ? 'ADMIN' : 'MEMBER';
        if (!memberSnap.exists()) {
          await setDoc(memberRef, {
            userId: user.uid,
            companyId: cid,
            companyCode: ccode,
            syncRole,
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
          });
        } else {
          const existingRole = String(memberSnap.data().syncRole || 'MEMBER');
          if (existingRole === 'ADMIN') syncRole = 'ADMIN';
        }

        if (!cancelled) {
          setCanWrite(isSuperAdmin || ownerUid === user.uid || syncRole === 'ADMIN');
          setWorkspaceReady(true);
        }
      } catch (err: unknown) {
        if (!cancelled) {
          const msg = err instanceof Error ? err.message : 'Unable to connect workspace.';
          setErrorBanner(msg);
          setWorkspaceReady(false);
        }
      }
    }

    void bootstrapWorkspace();
    return () => {
      cancelled = true;
    };
  }, [services, user.uid, user.displayName, user.email, isSuperAdmin, companyId, companyCode]);

  // Attach real-time Firestore snapshot listeners for all 4 company sync_state documents
  useEffect(() => {
    if (!services || !workspaceReady) return;
    const db = services.db;
    const cid = sanitizeId(companyId);

    const unsubSupervisors = onSnapshot(
      doc(db, 'companies', cid, 'sync_state', 'supervisors'),
      (snap) => {
        if (snap.exists()) {
          const d = snap.data();
          const rawList = Array.isArray(d.records) ? d.records : [];
          const parsed: CloudSupervisorRecord[] = rawList
            .filter((item): item is Record<string, unknown> => Boolean(item && typeof item === 'object'))
            .map((item, idx) => ({
              id: String(item.id || `sup-${idx}`),
              companyId: String(item.companyId || cid),
              fullName: String(item.fullName || ''),
              roleTitle: String(item.roleTitle || 'On-Duty Supervisor'),
              department: String(item.department || 'Operations'),
              phoneNumber: String(item.phoneNumber || ''),
              shiftType:
                item.shiftType === 'STAFF_SHIFT' || item.shiftType === 'NEXT_SHIFT'
                  ? item.shiftType
                  : 'PRESENT_SHIFT',
              shiftWindow: String(item.shiftWindow || '08:00 – 16:00'),
              active: item.active !== false,
              updatedAtMillis: Number(item.updatedAtMillis || Date.now()),
              contactType: item.contactType === 'SHIFT_MOBILE' ? 'SHIFT_MOBILE' : 'SUPERVISOR',
              supervisorGender:
                item.supervisorGender === 'FEMALE' || item.supervisorGender === 'ALL'
                  ? item.supervisorGender
                  : 'MALE',
              shiftName: String(item.shiftName || 'Morning Shift'),
              priorityOrder: Math.max(1, Number(item.priorityOrder || 1)),
              operationalPurpose: String(item.operationalPurpose || 'Primary Shift Operations'),
            }));
          setSupervisors(parsed);
          setSupervisorRevision(Number(d.revision || 1));
          setSupervisorsDocExists(true);
        } else {
          setSupervisors([]);
          setSupervisorRevision(0);
          setSupervisorsDocExists(false);
        }
      },
      (err) => setErrorBanner(`Supervisors listener error: ${err.message}`),
    );

    const unsubTheme = onSnapshot(
      doc(db, 'companies', cid, 'sync_state', 'theme'),
      (snap) => {
        if (snap.exists()) {
          const d = snap.data();
          setThemeState({
            companyId: cid,
            companyName: String(d.companyName || companyName),
            activeMode: d.activeMode === 'FESTIVAL' ? 'FESTIVAL' : 'DUTY',
            supervisorDutyPhotoAccess: Boolean(d.supervisorDutyPhotoAccess),
            festivalEventTitle: String(d.festivalEventTitle || ''),
            festivalThemeKey: String(d.festivalThemeKey || 'DEFAULT'),
            updatedByCode: String(d.updatedByCode || 'ADMIN'),
            updatedByName: String(d.updatedByName || 'KV Admin'),
          });
          setThemeDocExists(true);
        } else {
          setThemeDocExists(false);
        }
      },
      (err) => setErrorBanner(`Theme listener error: ${err.message}`),
    );

    const unsubGeofence = onSnapshot(
      doc(db, 'companies', cid, 'sync_state', 'geofence'),
      (snap) => {
        if (snap.exists()) {
          const d = snap.data();
          setGeofenceState({
            companyId: cid,
            siteId: String(d.siteId || `site-${cid}`),
            name: String(d.name || 'Authorized Campus'),
            address: String(d.address || ''),
            latitude: Number(d.latitude ?? 17.4486),
            longitude: Number(d.longitude ?? 78.3908),
            radiusMeters: Number(d.radiusMeters ?? 300),
            active: d.active !== false,
            maxAccuracyMeters: Number(d.maxAccuracyMeters ?? 85),
            blockMockLocations: d.blockMockLocations !== false,
            enforceOnShiftLogin: d.enforceOnShiftLogin !== false,
          });
          setGeofenceDocExists(true);
        } else {
          setGeofenceDocExists(false);
        }
      },
      (err) => setErrorBanner(`Geofence listener error: ${err.message}`),
    );

    const unsubDirectory = onSnapshot(
      doc(db, 'companies', cid, 'sync_state', 'directory'),
      (snap) => {
        if (snap.exists()) {
          const d = snap.data();
          const rawList = Array.isArray(d.records) ? d.records : [];
          const parsed: CloudDirectoryRecord[] = rawList
            .filter((item): item is Record<string, unknown> => Boolean(item && typeof item === 'object'))
            .map((item, idx) => ({
              id: String(item.id || `emp-${idx}`),
              employeeCode: String(item.employeeCode || ''),
              fullName: String(item.fullName || ''),
              department: String(item.department || 'Operations'),
              designation: String(item.designation || 'Staff'),
              shiftName: String(item.shiftName || 'Morning Shift'),
              shiftStartHour: Number(item.shiftStartHour ?? 8),
              shiftStartMinute: Number(item.shiftStartMinute ?? 0),
              shiftEndHour: Number(item.shiftEndHour ?? 16),
              shiftEndMinute: Number(item.shiftEndMinute ?? 0),
              role: String(item.role || 'EMPLOYEE'),
              active: item.active !== false,
              companyId: String(item.companyId || cid),
              companyName: String(item.companyName || companyName),
              gender: String(item.gender || 'MALE'),
              buildingName: String(item.buildingName || 'Main Building'),
              assignedFloorName: String(item.assignedFloorName || '1st Floor'),
              assignedAreaName: String(item.assignedAreaName || 'Zone A'),
              assignedSupervisorCode: String(item.assignedSupervisorCode || ''),
              assignedSupervisorPhone: String(item.assignedSupervisorPhone || ''),
              contactNumber: String(item.contactNumber || ''),
              reportingSupervisor: String(item.reportingSupervisor || ''),
            }));
          setDirectoryRecords(parsed);
          setDirectoryRevision(Number(d.revision || 1));
          setDirectoryDocExists(true);
        } else {
          setDirectoryRecords([]);
          setDirectoryRevision(0);
          setDirectoryDocExists(false);
        }
      },
      (err) => setErrorBanner(`Directory listener error: ${err.message}`),
    );

    return () => {
      unsubSupervisors();
      unsubTheme();
      unsubGeofence();
      unsubDirectory();
    };
  }, [services, workspaceReady, companyId, companyName]);

  async function publishSupervisors(nextRecords: CloudSupervisorRecord[], successMsg: string) {
    if (!services) return;
    if (!canWrite) {
      setErrorBanner('Read-only access: only Super Admin or assigned Company Admin can publish changes.');
      return;
    }
    setBusy(true);
    setErrorBanner(null);
    try {
      const db = services.db;
      const cid = sanitizeId(companyId);
      const ref = doc(db, 'companies', cid, 'sync_state', 'supervisors');
      const nextRevision = Math.max(1, supervisorRevision + 1);
      const actorCode = (user.email?.split('@')[0] || 'WEB_ADMIN').slice(0, 60);
      const sanitizedRecords = nextRecords.slice(0, 100).map((r) => ({
        id: sanitizeId(r.id, `sup-${Date.now()}`),
        companyId: cid,
        fullName: r.fullName.trim().slice(0, 120),
        roleTitle: r.roleTitle.trim().slice(0, 120) || 'On-Duty Supervisor',
        department: r.department.trim().slice(0, 120) || 'Operations',
        phoneNumber: r.phoneNumber.trim().slice(0, 40),
        shiftType: r.shiftType,
        shiftWindow: r.shiftWindow.trim().slice(0, 60) || '08:00 – 16:00',
        active: Boolean(r.active),
        updatedAtMillis: Date.now(),
        contactType: r.contactType,
        supervisorGender: r.contactType === 'SHIFT_MOBILE' ? 'ALL' : r.supervisorGender,
        shiftName: r.shiftName.trim().slice(0, 80) || 'Morning Shift',
        priorityOrder: Math.max(1, Math.min(999, Number(r.priorityOrder || 1))),
        operationalPurpose: r.operationalPurpose.trim().slice(0, 160) || 'Primary Shift Operations',
      }));

      if (supervisorsDocExists) {
        await updateDoc(ref, {
          records: sanitizedRecords,
          revision: nextRevision,
          updatedByCode: actorCode,
          updatedByUid: user.uid,
          updatedAt: serverTimestamp(),
        });
      } else {
        await setDoc(ref, {
          companyId: cid,
          records: sanitizedRecords,
          revision: nextRevision,
          updatedByCode: actorCode,
          updatedByUid: user.uid,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      }
      setBanner(`${successMsg} — synced live to all ${companyName} Android phones!`);
    } catch (err: unknown) {
      setErrorBanner(err instanceof Error ? err.message : 'Failed to publish supervisors.');
    } finally {
      setBusy(false);
    }
  }

  async function handleSaveSupervisorForm(e: React.FormEvent) {
    e.preventDefault();
    if (!formName.trim() || formPhone.replace(/\D/g, '').length < 5) {
      setErrorBanner('Enter a valid name/label and phone number (at least 5 digits).');
      return;
    }
    const cid = sanitizeId(companyId);
    const id = editingId || `${formContactType === 'SHIFT_MOBILE' ? 'sm' : 'sup'}-${Date.now()}`;
    const record: CloudSupervisorRecord = {
      id,
      companyId: cid,
      fullName: formName.trim(),
      roleTitle:
        formRoleTitle.trim() ||
        (formContactType === 'SHIFT_MOBILE' ? 'Official Shift Mobile' : 'Floor Duty Supervisor'),
      department: formDepartment.trim() || 'Operations',
      phoneNumber: formPhone.trim(),
      shiftType: formShiftType,
      shiftWindow: formShiftWindow.trim() || '06:00 – 14:00',
      active: true,
      updatedAtMillis: Date.now(),
      contactType: formContactType,
      supervisorGender: formContactType === 'SHIFT_MOBILE' ? 'ALL' : formGender,
      shiftName: formShiftName.trim() || 'Morning Shift',
      priorityOrder: Math.max(1, Number(formPriority || 1)),
      operationalPurpose: formPurpose.trim() || 'Primary Shift Operations',
    };

    const next = editingId
      ? supervisors.map((s) => (s.id === editingId ? record : s))
      : [...supervisors, record];

    await publishSupervisors(
      next,
      editingId ? `Updated ${record.fullName}` : `Added ${record.fullName}`,
    );
    resetSupervisorForm();
  }

  function resetSupervisorForm() {
    setEditingId(null);
    setFormName('');
    setFormPhone('');
    setFormRoleTitle(formContactType === 'SHIFT_MOBILE' ? 'Official Shift Mobile' : 'Floor Duty Supervisor');
    setFormDepartment('Operations');
    setFormShiftName('Morning Shift');
    setFormShiftType('PRESENT_SHIFT');
    setFormShiftWindow('06:00 – 14:00');
    setFormGender('MALE');
    setFormPriority(1);
    setFormPurpose('Primary Shift Operations');
  }

  function startEditSupervisor(rec: CloudSupervisorRecord) {
    setEditingId(rec.id);
    setFormContactType(rec.contactType);
    setFormName(rec.fullName);
    setFormPhone(rec.phoneNumber);
    setFormRoleTitle(rec.roleTitle);
    setFormDepartment(rec.department);
    setFormShiftName(rec.shiftName);
    setFormShiftType(rec.shiftType);
    setFormShiftWindow(rec.shiftWindow);
    setFormGender(rec.supervisorGender);
    setFormPriority(rec.priorityOrder);
    setFormPurpose(rec.operationalPurpose);
  }

  async function handleSaveTheme(e: React.FormEvent) {
    e.preventDefault();
    if (!services || !canWrite) return;
    setBusy(true);
    setErrorBanner(null);
    try {
      const db = services.db;
      const cid = sanitizeId(companyId);
      const ref = doc(db, 'companies', cid, 'sync_state', 'theme');
      const actorCode = (user.email?.split('@')[0] || 'WEB_ADMIN').slice(0, 60);
      const actorName = (user.displayName || user.email || 'Web Admin').slice(0, 120);
      const title =
        themeState.activeMode === 'FESTIVAL'
          ? (themeState.festivalEventTitle.trim() || `${companyName} Festival Celebration`).slice(0, 120)
          : '';
      const themeKey =
        themeState.activeMode === 'FESTIVAL'
          ? (themeState.festivalThemeKey.trim() || 'FESTIVAL_GOLD').slice(0, 60)
          : 'DEFAULT';

      if (themeDocExists) {
        await updateDoc(ref, {
          companyName: companyName.trim().slice(0, 120) || 'Carelon',
          activeMode: themeState.activeMode,
          supervisorDutyPhotoAccess: Boolean(themeState.supervisorDutyPhotoAccess),
          festivalEventTitle: title,
          festivalThemeKey: themeKey,
          updatedByCode: actorCode,
          updatedByName: actorName,
          updatedByUid: user.uid,
          updatedAt: serverTimestamp(),
        });
      } else {
        await setDoc(ref, {
          companyId: cid,
          companyName: companyName.trim().slice(0, 120) || 'Carelon',
          activeMode: themeState.activeMode,
          supervisorDutyPhotoAccess: Boolean(themeState.supervisorDutyPhotoAccess),
          festivalEventTitle: title,
          festivalThemeKey: themeKey,
          updatedByCode: actorCode,
          updatedByName: actorName,
          updatedByUid: user.uid,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      }
      setBanner(
        `Published ${themeState.activeMode} MODE for ${companyName} (other companies remain isolated).`,
      );
    } catch (err: unknown) {
      setErrorBanner(err instanceof Error ? err.message : 'Failed to update theme.');
    } finally {
      setBusy(false);
    }
  }

  async function handleSaveGeofence(e: React.FormEvent) {
    e.preventDefault();
    if (!services || !canWrite) return;
    if (
      geofenceState.latitude < -90 ||
      geofenceState.latitude > 90 ||
      geofenceState.longitude < -180 ||
      geofenceState.longitude > 180 ||
      geofenceState.radiusMeters < 20 ||
      geofenceState.radiusMeters > 25000
    ) {
      setErrorBanner('Enter valid latitude (-90..90), longitude (-180..180), and radius (20..25000m).');
      return;
    }
    setBusy(true);
    setErrorBanner(null);
    try {
      const db = services.db;
      const cid = sanitizeId(companyId);
      const ref = doc(db, 'companies', cid, 'sync_state', 'geofence');
      const actorCode = (user.email?.split('@')[0] || 'WEB_ADMIN').slice(0, 60);
      const payload = {
        siteId: sanitizeId(geofenceState.siteId || `site-${cid}`, `site-${cid}`),
        name: (geofenceState.name.trim() || `${companyName} Campus`).slice(0, 120),
        address: geofenceState.address.trim().slice(0, 240),
        latitude: Number(geofenceState.latitude),
        longitude: Number(geofenceState.longitude),
        radiusMeters: Math.max(20, Math.min(25000, Number(geofenceState.radiusMeters))),
        active: Boolean(geofenceState.active),
        maxAccuracyMeters: Math.max(10, Math.min(500, Number(geofenceState.maxAccuracyMeters))),
        blockMockLocations: Boolean(geofenceState.blockMockLocations),
        enforceOnShiftLogin: Boolean(geofenceState.enforceOnShiftLogin),
        updatedByCode: actorCode,
        updatedByUid: user.uid,
        updatedAt: serverTimestamp(),
      };

      if (geofenceDocExists) {
        await updateDoc(ref, payload);
      } else {
        await setDoc(ref, {
          companyId: cid,
          ...payload,
          createdAt: serverTimestamp(),
        });
      }
      setBanner(`Campus Geofence synced live to all ${companyName} devices.`);
    } catch (err: unknown) {
      setErrorBanner(err instanceof Error ? err.message : 'Failed to save geofence.');
    } finally {
      setBusy(false);
    }
  }

  async function publishDirectory(nextList: CloudDirectoryRecord[], msg: string) {
    if (!services || !canWrite) return;
    setBusy(true);
    setErrorBanner(null);
    try {
      const db = services.db;
      const cid = sanitizeId(companyId);
      const ref = doc(db, 'companies', cid, 'sync_state', 'directory');
      const nextRev = Math.max(1, directoryRevision + 1);
      const actorCode = (user.email?.split('@')[0] || 'WEB_ADMIN').slice(0, 60);
      const sanitized = nextList.slice(0, 250);
      if (directoryDocExists) {
        await updateDoc(ref, {
          records: sanitized,
          revision: nextRev,
          updatedByCode: actorCode,
          updatedByUid: user.uid,
          updatedAt: serverTimestamp(),
        });
      } else {
        await setDoc(ref, {
          companyId: cid,
          records: sanitized,
          revision: nextRev,
          updatedByCode: actorCode,
          updatedByUid: user.uid,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      }
      setBanner(msg);
    } catch (err: unknown) {
      setErrorBanner(err instanceof Error ? err.message : 'Failed to publish directory.');
    } finally {
      setBusy(false);
    }
  }

  async function handleAddDirectoryRecord(e: React.FormEvent) {
    e.preventDefault();
    if (!dirCode.trim() || !dirName.trim()) {
      setErrorBanner('Employee ID and Full Name are required.');
      return;
    }
    const cid = sanitizeId(companyId);
    const nextRec: CloudDirectoryRecord = {
      id: `emp-${sanitizeId(dirCode)}-${Date.now()}`,
      employeeCode: dirCode.trim().toUpperCase(),
      fullName: dirName.trim(),
      department: dirDept.trim() || 'Operations',
      designation: dirRole === 'SUPERVISOR' ? 'Shift Supervisor' : 'Operations Staff',
      shiftName: dirShift.trim() || 'Morning Shift',
      shiftStartHour: 8,
      shiftStartMinute: 0,
      shiftEndHour: 16,
      shiftEndMinute: 0,
      role: dirRole,
      active: true,
      companyId: cid,
      companyName,
      gender: 'MALE',
      buildingName: 'Main Building',
      assignedFloorName: dirFloor.trim() || '1st Floor',
      assignedAreaName: 'Zone A',
      assignedSupervisorCode: '',
      assignedSupervisorPhone: '',
      contactNumber: dirPhone.trim(),
      reportingSupervisor: '',
    };
    await publishDirectory(
      [...directoryRecords, nextRec],
      `Added ${nextRec.employeeCode} (${nextRec.fullName}) to ${companyName} live directory.`,
    );
    setDirCode('');
    setDirName('');
    setDirPhone('');
  }

  async function handleSwitchCompanyByCode(e: React.FormEvent) {
    e.preventDefault();
    if (!services) return;
    const normalized = normalizeCode(lookupCodeInput, '');
    if (normalized.length < 2) {
      setErrorBanner('Enter a valid company code (minimum 2 characters).');
      return;
    }
    setBusy(true);
    setErrorBanner(null);
    try {
      const snap = await getDoc(doc(services.db, 'company_codes', normalized));
      if (!snap.exists()) {
        setErrorBanner(`Company code '${normalized}' was not found in Firestore.`);
        return;
      }
      const d = snap.data();
      setCompanyId(String(d.companyId || 'comp-carelon'));
      setCompanyCode(normalized);
      setCompanyName(String(d.companyName || normalized));
      setBanner(`Switched live console to ${String(d.companyName || normalized)} (${normalized}).`);
    } catch (err: unknown) {
      setErrorBanner(err instanceof Error ? err.message : 'Failed to look up company code.');
    } finally {
      setBusy(false);
    }
  }

  async function handleCreateCompanyWorkspace(e: React.FormEvent) {
    e.preventDefault();
    if (!services) return;
    const cid = sanitizeId(newCompId || `comp-${newCompName.toLowerCase().replace(/[^a-z0-9]+/g, '-')}`, '');
    const ccode = normalizeCode(newCompCode, '');
    const cname = newCompName.trim();
    if (!cid || ccode.length < 2 || cname.length < 2) {
      setErrorBanner('Company Name, Company ID, and unique Company Code (min 2 chars) are required.');
      return;
    }
    setBusy(true);
    setErrorBanner(null);
    try {
      const db = services.db;
      await setDoc(doc(db, 'companies', cid), {
        companyCode: ccode,
        companyName: cname,
        companyStatus: 'ACTIVE',
        ownerUid: user.uid,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      await setDoc(doc(db, 'company_codes', ccode), {
        companyId: cid,
        companyName: cname,
        companyStatus: 'ACTIVE',
        ownerUid: user.uid,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      await setDoc(doc(db, 'companies', cid, 'members', user.uid), {
        userId: user.uid,
        companyId: cid,
        companyCode: ccode,
        syncRole: 'ADMIN',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      setCompanyId(cid);
      setCompanyCode(ccode);
      setCompanyName(cname);
      setNewCompId('');
      setNewCompName('');
      setNewCompCode('');
      setBanner(`Created isolated workspace '${cname}' with code '${ccode}'.`);
    } catch (err: unknown) {
      setErrorBanner(err instanceof Error ? err.message : 'Unable to create company workspace.');
    } finally {
      setBusy(false);
    }
  }

  async function handleGrantMemberRole(e: React.FormEvent) {
    e.preventDefault();
    if (!services || !canWrite) return;
    const uid = sanitizeId(grantMemberUid, '');
    if (!uid) {
      setErrorBanner('Enter a valid Firebase User UID.');
      return;
    }
    setBusy(true);
    setErrorBanner(null);
    try {
      const cid = sanitizeId(companyId);
      const ref = doc(services.db, 'companies', cid, 'members', uid);
      const existing = await getDoc(ref);
      if (existing.exists()) {
        await updateDoc(ref, {
          syncRole: grantMemberRole,
          companyCode: normalizeCode(companyCode),
          updatedAt: serverTimestamp(),
        });
      } else {
        await setDoc(ref, {
          userId: uid,
          companyId: cid,
          companyCode: normalizeCode(companyCode),
          syncRole: grantMemberRole,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      }
      setGrantMemberUid('');
      setBanner(`Assigned ${grantMemberRole} privileges for UID '${uid}' in ${companyName}.`);
    } catch (err: unknown) {
      setErrorBanner(err instanceof Error ? err.message : 'Unable to update member role.');
    } finally {
      setBusy(false);
    }
  }

  const filteredSupervisors = useMemo(() => {
    const list = supervisors.filter((s) =>
      contactFilter === 'ALL' ? true : s.contactType === contactFilter,
    );
    return [...list].sort((a, b) => {
      if (a.contactType !== b.contactType) {
        return a.contactType === 'SHIFT_MOBILE' ? -1 : 1;
      }
      return a.priorityOrder - b.priorityOrder || a.fullName.localeCompare(b.fullName);
    });
  }, [supervisors, contactFilter]);

  const filteredDirectory = useMemo(() => {
    const q = directorySearch.trim().toLowerCase();
    if (!q) return directoryRecords;
    return directoryRecords.filter((r) =>
      `${r.employeeCode} ${r.fullName} ${r.role} ${r.department} ${r.assignedFloorName} ${r.contactNumber}`
        .toLowerCase()
        .includes(q),
    );
  }, [directoryRecords, directorySearch]);

  const shiftMobileCount = supervisors.filter((s) => s.contactType === 'SHIFT_MOBILE').length;
  const supervisorCount = supervisors.filter((s) => s.contactType !== 'SHIFT_MOBILE').length;

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900 flex flex-col lg:flex-row">
      {/* Sidebar */}
      <aside className="lg:w-72 bg-slate-950 text-slate-100 flex-shrink-0 flex flex-col justify-between">
        <div>
          <div className="p-5 border-b border-slate-800">
            <div className="flex items-center justify-between">
              <span className="text-[11px] font-mono tracking-widest text-emerald-400">
                KV WORKPLACE CLOUD
              </span>
              <span className="inline-flex items-center gap-1.5 rounded-full bg-emerald-500/15 px-2.5 py-0.5 text-[10px] font-semibold text-emerald-300">
                <span className="h-1.5 w-1.5 rounded-full bg-emerald-400 animate-pulse" />
                LIVE SYNC
              </span>
            </div>
            <h1 className="text-lg font-bold mt-1.5">{companyName}</h1>
            <p className="text-xs font-mono text-slate-400">
              Code: {companyCode} • {companyStatus}
            </p>
          </div>

          <nav className="p-3 space-y-1.5">
            {(
              [
                ['SUPERVISORS', `Supervisors & Shift Mobiles (${supervisors.length})`],
                ['THEME', `Duty / Festival Mode (${themeState.activeMode})`],
                ['GEOFENCE', 'Campus Geofence Perimeter'],
                ['DIRECTORY', `Staff Directory (${directoryRecords.length})`],
                ['COMPANIES', 'Companies & Admin Access'],
              ] as Array<[CloudTab, string]>
            ).map(([id, label]) => (
              <button
                key={id}
                onClick={() => setActiveTab(id)}
                className={`w-full text-left px-3.5 py-2.5 rounded-xl text-sm font-medium transition ${
                  activeTab === id
                    ? 'bg-blue-600 text-white shadow-sm'
                    : 'text-slate-300 hover:bg-slate-800'
                }`}
              >
                {label}
              </button>
            ))}
          </nav>
        </div>

        <div className="p-4 border-t border-slate-800 space-y-2.5">
          <div className="rounded-xl bg-slate-900 border border-slate-800 p-3">
            <p className="text-[10px] font-mono uppercase tracking-wider text-blue-400">
              {isSuperAdmin ? 'SUPER ADMIN (VERIFIED)' : canWrite ? 'COMPANY ADMIN' : 'COMPANY MEMBER (READ-ONLY)'}
            </p>
            <p className="text-xs text-slate-200 truncate mt-0.5">{user.email}</p>
            <p className="text-[10px] font-mono text-slate-500 truncate mt-0.5">
              UID: {user.uid}
            </p>
          </div>
          <button
            onClick={onSwitchToServerMode}
            className="w-full rounded-xl bg-slate-800 hover:bg-slate-700 px-3 py-2 text-xs font-semibold text-slate-200 transition"
          >
            Switch to NestJS / SQL Server Mode
          </button>
          <button
            onClick={async () => {
              await signOutFirebase();
              onSignedOut();
            }}
            className="w-full rounded-xl border border-rose-500/40 text-rose-300 hover:bg-rose-950 px-3 py-2 text-xs font-semibold transition"
          >
            Sign Out Google Account
          </button>
        </div>
      </aside>

      {/* Main Content */}
      <main className="flex-1 p-5 lg:p-8 space-y-6 overflow-y-auto">
        {/* Top KPI Bar */}
        <header className="flex flex-col md:flex-row md:items-center md:justify-between gap-4">
          <div>
            <h2 className="text-2xl font-bold text-slate-900">
              Centralized Multi-Phone Backend Website
            </h2>
            <p className="text-sm text-slate-500">
              Connected live to Firestore database{' '}
              <span className="font-mono text-xs text-slate-700">
                {DEFAULT_FIRESTORE_DATABASE_ID}
              </span>{' '}
              — changes push instantaneously to all connected {companyName} Android phones.
            </p>
          </div>
          <div className="flex flex-wrap gap-2">
            <span className="rounded-xl bg-blue-50 border border-blue-200 px-3 py-1.5 text-xs font-semibold text-blue-700">
              Shift Mobiles: {shiftMobileCount}
            </span>
            <span className="rounded-xl bg-emerald-50 border border-emerald-200 px-3 py-1.5 text-xs font-semibold text-emerald-700">
              Supervisors: {supervisorCount}
            </span>
            <span className="rounded-xl bg-amber-50 border border-amber-200 px-3 py-1.5 text-xs font-semibold text-amber-800">
              Mode: {themeState.activeMode}
            </span>
          </div>
        </header>

        {banner && (
          <div className="rounded-xl bg-emerald-50 border border-emerald-200 px-4 py-3 text-sm text-emerald-800 flex items-center justify-between">
            <span>{banner}</span>
            <button onClick={() => setBanner(null)} className="text-xs font-bold underline">
              Dismiss
            </button>
          </div>
        )}
        {errorBanner && (
          <div className="rounded-xl bg-rose-50 border border-rose-200 px-4 py-3 text-sm text-rose-700 flex items-center justify-between">
            <span>{errorBanner}</span>
            <button onClick={() => setErrorBanner(null)} className="text-xs font-bold underline">
              Dismiss
            </button>
          </div>
        )}

        {/* TAB 1: SUPERVISORS & SHIFT MOBILES */}
        {activeTab === 'SUPERVISORS' && (
          <div className="grid grid-cols-1 xl:grid-cols-3 gap-6">
            {/* Add / Edit Form */}
            <form
              onSubmit={handleSaveSupervisorForm}
              className="bg-white border border-slate-200 rounded-2xl p-5 space-y-3.5 shadow-sm h-fit"
            >
              <div className="flex items-center justify-between">
                <h3 className="font-bold text-slate-900">
                  {editingId ? 'Edit Live Contact' : 'Deploy Supervisor / Shift Mobile'}
                </h3>
                {editingId && (
                  <button
                    type="button"
                    onClick={resetSupervisorForm}
                    className="text-xs text-slate-500 hover:underline"
                  >
                    Cancel Edit
                  </button>
                )}
              </div>

              <div className="grid grid-cols-2 gap-2">
                <button
                  type="button"
                  onClick={() => {
                    setFormContactType('SUPERVISOR');
                    if (formRoleTitle === 'Official Shift Mobile') setFormRoleTitle('Floor Duty Supervisor');
                  }}
                  className={`rounded-xl py-2 text-xs font-semibold border transition ${
                    formContactType === 'SUPERVISOR'
                      ? 'bg-emerald-600 text-white border-emerald-600'
                      : 'bg-slate-50 text-slate-700 border-slate-200'
                  }`}
                >
                  Shift Supervisor
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setFormContactType('SHIFT_MOBILE');
                    if (formRoleTitle === 'Floor Duty Supervisor') setFormRoleTitle('Official Shift Mobile');
                  }}
                  className={`rounded-xl py-2 text-xs font-semibold border transition ${
                    formContactType === 'SHIFT_MOBILE'
                      ? 'bg-blue-600 text-white border-blue-600'
                      : 'bg-slate-50 text-slate-700 border-slate-200'
                  }`}
                >
                  Official Shift Mobile
                </button>
              </div>

              <input
                className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm"
                placeholder={
                  formContactType === 'SHIFT_MOBILE'
                    ? 'Shift Mobile Label (e.g. 1st Shift Mobile Desk)'
                    : 'Supervisor Full Name (e.g. Rajesh Kumar)'
                }
                value={formName}
                onChange={(e) => setFormName(e.target.value)}
                required
              />
              <input
                className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm font-mono"
                placeholder="Direct Phone Number (e.g. +91 9876543210)"
                value={formPhone}
                onChange={(e) => setFormPhone(e.target.value)}
                required
              />
              <div className="grid grid-cols-2 gap-2">
                <input
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                  placeholder="Shift Name"
                  value={formShiftName}
                  onChange={(e) => setFormShiftName(e.target.value)}
                />
                <input
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                  placeholder="06:00 – 14:00"
                  value={formShiftWindow}
                  onChange={(e) => setFormShiftWindow(e.target.value)}
                />
              </div>
              <div className="grid grid-cols-2 gap-2">
                <input
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                  placeholder="Role / Title"
                  value={formRoleTitle}
                  onChange={(e) => setFormRoleTitle(e.target.value)}
                />
                <input
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                  placeholder="Department"
                  value={formDepartment}
                  onChange={(e) => setFormDepartment(e.target.value)}
                />
              </div>
              <div className="grid grid-cols-2 gap-2">
                <select
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm bg-white"
                  value={formShiftType}
                  onChange={(e) =>
                    setFormShiftType(
                      e.target.value as 'PRESENT_SHIFT' | 'STAFF_SHIFT' | 'NEXT_SHIFT',
                    )
                  }
                >
                  <option value="PRESENT_SHIFT">Present Shift</option>
                  <option value="STAFF_SHIFT">Staff Shift</option>
                  <option value="NEXT_SHIFT">Next Shift</option>
                </select>
                {formContactType === 'SHIFT_MOBILE' ? (
                  <input
                    type="number"
                    min={1}
                    max={99}
                    className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                    placeholder="Priority (1 = top)"
                    value={formPriority}
                    onChange={(e) => setFormPriority(Number(e.target.value) || 1)}
                  />
                ) : (
                  <select
                    className="rounded-xl border border-slate-300 px-3 py-2 text-sm bg-white"
                    value={formGender}
                    onChange={(e) =>
                      setFormGender(e.target.value as 'MALE' | 'FEMALE' | 'ALL')
                    }
                  >
                    <option value="MALE">Male Supervisor</option>
                    <option value="FEMALE">Female Supervisor</option>
                  </select>
                )}
              </div>

              <button
                type="submit"
                disabled={busy || !canWrite}
                className="w-full rounded-xl bg-blue-600 hover:bg-blue-500 disabled:opacity-50 text-white py-2.5 text-sm font-semibold transition"
              >
                {busy
                  ? 'Syncing to Cloud...'
                  : editingId
                    ? 'Update & Sync All Phones'
                    : 'Save & Push Live to All Phones'}
              </button>
              {!canWrite && (
                <p className="text-xs text-amber-700">
                  Signed-in account has read-only Member access for {companyName}. Sign in as Super Admin or Company Admin to edit.
                </p>
              )}
            </form>

            {/* Live Directory List */}
            <div className="xl:col-span-2 bg-white border border-slate-200 rounded-2xl p-5 shadow-sm space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <h3 className="font-bold text-slate-900">
                    Live Synced Roster (Rev #{supervisorRevision})
                  </h3>
                  <p className="text-xs text-slate-500">
                    Displayed automatically on every {companyName} Android phone (Login screen + Work Launcher).
                  </p>
                </div>
                <div className="flex gap-1.5">
                  {(['ALL', 'SHIFT_MOBILE', 'SUPERVISOR'] as const).map((f) => (
                    <button
                      key={f}
                      onClick={() => setContactFilter(f)}
                      className={`rounded-lg px-3 py-1.5 text-xs font-semibold ${
                        contactFilter === f
                          ? 'bg-slate-900 text-white'
                          : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                      }`}
                    >
                      {f === 'ALL' ? 'All' : f === 'SHIFT_MOBILE' ? 'Shift Mobiles' : 'Supervisors'}
                    </button>
                  ))}
                </div>
              </div>

              {filteredSupervisors.length === 0 ? (
                <div className="rounded-xl border border-dashed border-slate-300 p-8 text-center text-sm text-slate-500">
                  No supervisors or shift mobile numbers synced for {companyName} yet. Add one on the left or tap &ldquo;Sync Now&rdquo; in the Admin Android app to push existing records here.
                </div>
              ) : (
                <div className="space-y-2.5">
                  {filteredSupervisors.map((rec) => (
                    <div
                      key={rec.id}
                      className="rounded-xl border border-slate-200 p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3 hover:border-blue-300 transition"
                    >
                      <div className="space-y-1">
                        <div className="flex flex-wrap items-center gap-2">
                          <span
                            className={`rounded-md px-2 py-0.5 text-[10px] font-bold uppercase ${
                              rec.contactType === 'SHIFT_MOBILE'
                                ? 'bg-blue-100 text-blue-700'
                                : 'bg-emerald-100 text-emerald-700'
                            }`}
                          >
                            {rec.contactType === 'SHIFT_MOBILE'
                              ? `SHIFT MOBILE • P${rec.priorityOrder}`
                              : `${rec.shiftType.replace('_', ' ')} • ${rec.supervisorGender}`}
                          </span>
                          <span className="font-semibold text-slate-900">{rec.fullName}</span>
                          {!rec.active && (
                            <span className="rounded-md bg-rose-100 text-rose-700 px-2 py-0.5 text-[10px] font-bold">
                              INACTIVE
                            </span>
                          )}
                        </div>
                        <p className="text-xs text-slate-600">
                          {rec.roleTitle} • {rec.department} • {rec.shiftName} ({rec.shiftWindow})
                        </p>
                        <p className="text-sm font-mono font-semibold text-blue-700">
                          {rec.phoneNumber}
                        </p>
                      </div>
                      {canWrite && (
                        <div className="flex items-center gap-2">
                          <button
                            onClick={() => startEditSupervisor(rec)}
                            className="rounded-lg border border-slate-300 px-3 py-1.5 text-xs font-semibold hover:bg-slate-100"
                          >
                            Edit
                          </button>
                          <button
                            onClick={() =>
                              void publishSupervisors(
                                supervisors.map((s) =>
                                  s.id === rec.id ? { ...s, active: !s.active } : s,
                                ),
                                `${rec.active ? 'Deactivated' : 'Activated'} ${rec.fullName}`,
                              )
                            }
                            className="rounded-lg border border-amber-300 text-amber-800 px-3 py-1.5 text-xs font-semibold hover:bg-amber-50"
                          >
                            {rec.active ? 'Disable' : 'Enable'}
                          </button>
                          <button
                            onClick={() =>
                              void publishSupervisors(
                                supervisors.filter((s) => s.id !== rec.id),
                                `Removed ${rec.fullName}`,
                              )
                            }
                            className="rounded-lg border border-rose-300 text-rose-700 px-3 py-1.5 text-xs font-semibold hover:bg-rose-50"
                          >
                            Delete
                          </button>
                        </div>
                      )}
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>
        )}

        {/* TAB 2: COMPANY DUTY / FESTIVAL MODE & THEME */}
        {activeTab === 'THEME' && (
          <form
            onSubmit={handleSaveTheme}
            className="max-w-2xl bg-white border border-slate-200 rounded-2xl p-6 space-y-5 shadow-sm"
          >
            <div>
              <h3 className="text-lg font-bold text-slate-900">
                Company-Isolated Workplace Mode & Festival Theme ({companyName})
              </h3>
              <p className="text-sm text-slate-500">
                Changes push in real time ONLY to {companyName} Admin, Supervisor, and Staff devices. Other companies are completely unaffected.
              </p>
            </div>

            <div className="grid grid-cols-2 gap-3">
              <button
                type="button"
                onClick={() => setThemeState((t) => ({ ...t, activeMode: 'DUTY' }))}
                className={`rounded-xl p-4 text-left border-2 transition ${
                  themeState.activeMode === 'DUTY'
                    ? 'border-emerald-600 bg-emerald-50'
                    : 'border-slate-200 hover:bg-slate-50'
                }`}
              >
                <p className="font-bold text-slate-900">DUTY MODE</p>
                <p className="text-xs text-slate-600 mt-1">
                  Standard workplace restrictions & duty-photo folder active.
                </p>
              </button>
              <button
                type="button"
                onClick={() => setThemeState((t) => ({ ...t, activeMode: 'FESTIVAL' }))}
                className={`rounded-xl p-4 text-left border-2 transition ${
                  themeState.activeMode === 'FESTIVAL'
                    ? 'border-amber-500 bg-amber-50'
                    : 'border-slate-200 hover:bg-slate-50'
                }`}
              >
                <p className="font-bold text-slate-900">FESTIVAL MODE</p>
                <p className="text-xs text-slate-600 mt-1">
                  Celebration banner & festive theme synced across {companyName} phones.
                </p>
              </button>
            </div>

            {themeState.activeMode === 'FESTIVAL' && (
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <input
                  className="rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm"
                  placeholder="Festival Event Title (e.g. Diwali Celebration 2026)"
                  value={themeState.festivalEventTitle}
                  onChange={(e) =>
                    setThemeState((t) => ({ ...t, festivalEventTitle: e.target.value }))
                  }
                />
                <select
                  className="rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm bg-white"
                  value={themeState.festivalThemeKey}
                  onChange={(e) =>
                    setThemeState((t) => ({ ...t, festivalThemeKey: e.target.value }))
                  }
                >
                  <option value="FESTIVAL_GOLD">Festival Gold</option>
                  <option value="DIWALI_GLOW">Diwali Glow</option>
                  <option value="ONAM_EMERALD">Onam Emerald</option>
                  <option value="NEW_YEAR_COBALT">New Year Cobalt</option>
                  <option value="DEFAULT">Default</option>
                </select>
              </div>
            )}

            <label className="flex items-center gap-3 rounded-xl border border-slate-200 p-3.5 cursor-pointer">
              <input
                type="checkbox"
                checked={themeState.supervisorDutyPhotoAccess}
                onChange={(e) =>
                  setThemeState((t) => ({
                    ...t,
                    supervisorDutyPhotoAccess: e.target.checked,
                  }))
                }
                className="h-4 w-4"
              />
              <div>
                <p className="text-sm font-semibold text-slate-900">
                  Global Supervisor Duty Photo Access
                </p>
                <p className="text-xs text-slate-500">
                  Allow all {companyName} supervisors to inspect captured Duty Photos on their devices.
                </p>
              </div>
            </label>

            <button
              type="submit"
              disabled={busy || !canWrite}
              className="rounded-xl bg-blue-600 hover:bg-blue-500 disabled:opacity-50 text-white px-5 py-2.5 text-sm font-semibold transition"
            >
              {busy ? 'Publishing Theme...' : `Publish Mode & Theme to ${companyName}`}
            </button>
          </form>
        )}

        {/* TAB 3: CAMPUS GEOFENCE */}
        {activeTab === 'GEOFENCE' && (
          <form
            onSubmit={handleSaveGeofence}
            className="max-w-2xl bg-white border border-slate-200 rounded-2xl p-6 space-y-4 shadow-sm"
          >
            <h3 className="text-lg font-bold text-slate-900">
              Authorized Campus Geofence ({companyName})
            </h3>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <input
                className="rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm"
                placeholder="Campus / Site Name"
                value={geofenceState.name}
                onChange={(e) => setGeofenceState((g) => ({ ...g, name: e.target.value }))}
                required
              />
              <input
                className="rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm"
                placeholder="Campus Address"
                value={geofenceState.address}
                onChange={(e) => setGeofenceState((g) => ({ ...g, address: e.target.value }))}
              />
              <input
                type="number"
                step="any"
                className="rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm font-mono"
                placeholder="Latitude"
                value={geofenceState.latitude}
                onChange={(e) =>
                  setGeofenceState((g) => ({ ...g, latitude: Number(e.target.value) }))
                }
                required
              />
              <input
                type="number"
                step="any"
                className="rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm font-mono"
                placeholder="Longitude"
                value={geofenceState.longitude}
                onChange={(e) =>
                  setGeofenceState((g) => ({ ...g, longitude: Number(e.target.value) }))
                }
                required
              />
              <input
                type="number"
                min={20}
                max={25000}
                className="rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm font-mono"
                placeholder="Radius (meters)"
                value={geofenceState.radiusMeters}
                onChange={(e) =>
                  setGeofenceState((g) => ({ ...g, radiusMeters: Number(e.target.value) }))
                }
                required
              />
              <input
                type="number"
                min={10}
                max={500}
                className="rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm font-mono"
                placeholder="Max GPS Accuracy (meters)"
                value={geofenceState.maxAccuracyMeters}
                onChange={(e) =>
                  setGeofenceState((g) => ({ ...g, maxAccuracyMeters: Number(e.target.value) }))
                }
                required
              />
            </div>

            <div className="flex flex-wrap gap-4 pt-1">
              <label className="flex items-center gap-2 text-sm">
                <input
                  type="checkbox"
                  checked={geofenceState.blockMockLocations}
                  onChange={(e) =>
                    setGeofenceState((g) => ({ ...g, blockMockLocations: e.target.checked }))
                  }
                />
                Block Mock / Spoofed GPS Locations
              </label>
              <label className="flex items-center gap-2 text-sm">
                <input
                  type="checkbox"
                  checked={geofenceState.enforceOnShiftLogin}
                  onChange={(e) =>
                    setGeofenceState((g) => ({ ...g, enforceOnShiftLogin: e.target.checked }))
                  }
                />
                Enforce Campus Perimeter on Shift Login
              </label>
            </div>

            <button
              type="submit"
              disabled={busy || !canWrite}
              className="rounded-xl bg-blue-600 hover:bg-blue-500 disabled:opacity-50 text-white px-5 py-2.5 text-sm font-semibold transition"
            >
              {busy ? 'Syncing Geofence...' : 'Save & Sync Campus Geofence'}
            </button>
          </form>
        )}

        {/* TAB 4: STAFF & SUPERVISOR OPERATIONAL DIRECTORY */}
        {activeTab === 'DIRECTORY' && (
          <div className="space-y-5">
            {canWrite && (
              <form
                onSubmit={handleAddDirectoryRecord}
                className="bg-white border border-slate-200 rounded-2xl p-5 shadow-sm grid grid-cols-1 md:grid-cols-4 gap-3"
              >
                <input
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm font-mono"
                  placeholder="Employee ID (e.g. KV-1024)"
                  value={dirCode}
                  onChange={(e) => setDirCode(e.target.value)}
                  required
                />
                <input
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                  placeholder="Full Name"
                  value={dirName}
                  onChange={(e) => setDirName(e.target.value)}
                  required
                />
                <input
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm font-mono"
                  placeholder="Phone Number"
                  value={dirPhone}
                  onChange={(e) => setDirPhone(e.target.value)}
                />
                <select
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm bg-white"
                  value={dirRole}
                  onChange={(e) =>
                    setDirRole(e.target.value as 'EMPLOYEE' | 'SUPERVISOR' | 'ADMIN')
                  }
                >
                  <option value="EMPLOYEE">Staff (EMPLOYEE)</option>
                  <option value="SUPERVISOR">Supervisor</option>
                  <option value="ADMIN">Company Admin</option>
                </select>
                <input
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                  placeholder="Department"
                  value={dirDept}
                  onChange={(e) => setDirDept(e.target.value)}
                />
                <input
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                  placeholder="Assigned Floor"
                  value={dirFloor}
                  onChange={(e) => setDirFloor(e.target.value)}
                />
                <input
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                  placeholder="Shift Name"
                  value={dirShift}
                  onChange={(e) => setDirShift(e.target.value)}
                />
                <button
                  type="submit"
                  disabled={busy}
                  className="rounded-xl bg-blue-600 hover:bg-blue-500 text-white px-4 py-2 text-sm font-semibold"
                >
                  Add & Sync Staff
                </button>
              </form>
            )}

            <div className="bg-white border border-slate-200 rounded-2xl p-5 shadow-sm space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <input
                  className="w-full sm:w-80 rounded-xl border border-slate-300 px-3.5 py-2 text-sm"
                  placeholder="Search ID, name, role, floor, phone..."
                  value={directorySearch}
                  onChange={(e) => setDirectorySearch(e.target.value)}
                />
                <button
                  type="button"
                  onClick={() => exportDirectoryCsv(companyId, filteredDirectory)}
                  className="rounded-xl border border-slate-300 hover:bg-slate-100 px-4 py-2 text-xs font-semibold"
                >
                  Export Directory CSV ({filteredDirectory.length})
                </button>
              </div>

              <div className="overflow-x-auto">
                <table className="w-full text-left text-sm">
                  <thead>
                    <tr className="border-b border-slate-200 text-xs uppercase text-slate-500">
                      <th className="py-2.5 pr-3">ID</th>
                      <th className="py-2.5 pr-3">Name</th>
                      <th className="py-2.5 pr-3">Role</th>
                      <th className="py-2.5 pr-3">Department / Floor</th>
                      <th className="py-2.5 pr-3">Shift</th>
                      <th className="py-2.5 pr-3">Phone</th>
                      <th className="py-2.5 pr-3">Status</th>
                      {canWrite && <th className="py-2.5 text-right">Action</th>}
                    </tr>
                  </thead>
                  <tbody>
                    {filteredDirectory.map((r) => (
                      <tr key={r.id} className="border-b border-slate-100">
                        <td className="py-2.5 pr-3 font-mono text-xs font-semibold text-blue-700">
                          {r.employeeCode}
                        </td>
                        <td className="py-2.5 pr-3 font-medium">{r.fullName}</td>
                        <td className="py-2.5 pr-3 text-xs">{r.role}</td>
                        <td className="py-2.5 pr-3 text-xs text-slate-600">
                          {r.department} • {r.assignedFloorName}
                        </td>
                        <td className="py-2.5 pr-3 text-xs">{r.shiftName}</td>
                        <td className="py-2.5 pr-3 font-mono text-xs">{r.contactNumber || '—'}</td>
                        <td className="py-2.5 pr-3">
                          <span
                            className={`rounded-md px-2 py-0.5 text-[10px] font-bold ${
                              r.active
                                ? 'bg-emerald-100 text-emerald-700'
                                : 'bg-rose-100 text-rose-700'
                            }`}
                          >
                            {r.active ? 'ACTIVE' : 'SUSPENDED'}
                          </span>
                        </td>
                        {canWrite && (
                          <td className="py-2.5 text-right">
                            <button
                              onClick={() =>
                                void publishDirectory(
                                  directoryRecords.map((item) =>
                                    item.id === r.id ? { ...item, active: !item.active } : item,
                                  ),
                                  `${r.employeeCode} marked ${r.active ? 'SUSPENDED' : 'ACTIVE'}.`,
                                )
                              }
                              className="text-xs font-semibold text-blue-600 hover:underline"
                            >
                              {r.active ? 'Suspend' : 'Activate'}
                            </button>
                          </td>
                        )}
                      </tr>
                    ))}
                    {filteredDirectory.length === 0 && (
                      <tr>
                        <td colSpan={8} className="py-8 text-center text-sm text-slate-500">
                          No staff records synced for {companyName} yet.
                        </td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>
            </div>
          </div>
        )}

        {/* TAB 5: MULTI-COMPANY WORKSPACES & ADMIN PRIVILEGES */}
        {activeTab === 'COMPANIES' && (
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
            <form
              onSubmit={handleSwitchCompanyByCode}
              className="bg-white border border-slate-200 rounded-2xl p-5 space-y-3.5 shadow-sm"
            >
              <h3 className="font-bold text-slate-900">Switch / Join Company by Code</h3>
              <p className="text-xs text-slate-500">
                Look up any registered company code (e.g. <span className="font-mono">CARELONDTSS</span>) to load its isolated sync workspace.
              </p>
              <input
                className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm font-mono uppercase"
                placeholder="Company Code"
                value={lookupCodeInput}
                onChange={(e) => setLookupCodeInput(e.target.value)}
                required
              />
              <button
                type="submit"
                disabled={busy}
                className="rounded-xl bg-slate-900 hover:bg-slate-800 text-white px-4 py-2.5 text-sm font-semibold"
              >
                Load Company Workspace
              </button>
            </form>

            <form
              onSubmit={handleCreateCompanyWorkspace}
              className="bg-white border border-slate-200 rounded-2xl p-5 space-y-3.5 shadow-sm"
            >
              <h3 className="font-bold text-slate-900">Create New Company Workspace</h3>
              <p className="text-xs text-slate-500">
                Registers a new company tenant in Firestore with strict company-level data separation.
              </p>
              <input
                className="w-full rounded-xl border border-slate-300 px-3.5 py-2 text-sm"
                placeholder="Company Name (e.g. Company B)"
                value={newCompName}
                onChange={(e) => setNewCompName(e.target.value)}
                required
              />
              <div className="grid grid-cols-2 gap-2">
                <input
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm font-mono"
                  placeholder="Company ID (e.g. comp-beta)"
                  value={newCompId}
                  onChange={(e) => setNewCompId(e.target.value)}
                />
                <input
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm font-mono uppercase"
                  placeholder="Unique Code (e.g. BETACORP)"
                  value={newCompCode}
                  onChange={(e) => setNewCompCode(e.target.value)}
                  required
                />
              </div>
              <button
                type="submit"
                disabled={busy}
                className="rounded-xl bg-blue-600 hover:bg-blue-500 text-white px-4 py-2.5 text-sm font-semibold"
              >
                Create Isolated Company
              </button>
            </form>

            {canWrite && (
              <form
                onSubmit={handleGrantMemberRole}
                className="lg:col-span-2 bg-white border border-slate-200 rounded-2xl p-5 space-y-3.5 shadow-sm"
              >
                <h3 className="font-bold text-slate-900">
                  Grant / Revoke Company Admin Sync Role ({companyName})
                </h3>
                <p className="text-xs text-slate-500">
                  Assign <span className="font-mono">ADMIN</span> (read/write for {companyName} only) or <span className="font-mono">MEMBER</span> (read-only live sync) to another user&apos;s Firebase UID. Only Super Admin or the Company Owner can elevate privileges.
                </p>
                <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                  <input
                    className="sm:col-span-2 rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm font-mono"
                    placeholder="Target User Firebase UID"
                    value={grantMemberUid}
                    onChange={(e) => setGrantMemberUid(e.target.value)}
                    required
                  />
                  <select
                    className="rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm bg-white"
                    value={grantMemberRole}
                    onChange={(e) =>
                      setGrantMemberRole(e.target.value as 'ADMIN' | 'MEMBER')
                    }
                  >
                    <option value="ADMIN">ADMIN (Assigned Company Write)</option>
                    <option value="MEMBER">MEMBER (Read-Only Sync)</option>
                  </select>
                </div>
                <button
                  type="submit"
                  disabled={busy}
                  className="rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white px-5 py-2.5 text-sm font-semibold"
                >
                  Save Company Role Assignment
                </button>
              </form>
            )}
          </div>
        )}
      </main>
    </div>
  );
}
