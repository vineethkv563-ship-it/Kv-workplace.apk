const test = require('node:test');
const fs = require('node:fs');
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require('@firebase/rules-unit-testing');

const PROJECT_ID = 'demo-no-project';
const DATABASE_ID = 'ai-studio-android-kvworkpl-9e587ff8-d3bd-42df-a9d4-41ee5337cbf9';
const SUPER_ADMIN_EMAIL = 'vineethkv563@gmail.com';
const SAMPLE_SHA256 = 'a'.repeat(64);

let testEnv;

function pastDate(offsetMs = 1500) {
  return new Date(Date.now() - offsetMs);
}

function futureDate(offsetMs = 60000) {
  return new Date(Date.now() + offsetMs);
}

function authDb(uid, claims = {}) {
  return testEnv.authenticatedContext(uid, claims).firestore(DATABASE_ID);
}

function unauthDb() {
  return testEnv.unauthenticatedContext().firestore(DATABASE_ID);
}

test.before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: fs.readFileSync('firestore.rules', 'utf8'),
      host: '127.0.0.1',
      port: 8085,
    },
  });
});

test.after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

test.beforeEach(async () => {
  await testEnv.clearFirestore();
});

test('1. Unauthenticated requests are denied across all collections including centralized backup collections', async () => {
  const db = unauthDb();
  const ts = pastDate();

  await assertFails(db.doc('users/user-1').get());
  await assertFails(db.doc('system_config/super_admin_backup').get());
  await assertFails(db.doc('system_backups/bkp-1').get());
  await assertFails(db.doc('system_sync_audit/aud-1').get());
  await assertFails(db.doc('company_codes/CARELONDTSS').get());
  await assertFails(db.doc('companies/comp-carelon').get());
  await assertFails(db.doc('companies/comp-carelon/members/user-1').get());
  await assertFails(db.doc('companies/comp-carelon/device_sync/dev-1').get());
  await assertFails(db.doc('companies/comp-carelon/sync_state/supervisors').get());
  await assertFails(db.doc('companies/comp-carelon/sync_state/theme').get());
  await assertFails(db.doc('companies/comp-carelon/sync_state/geofence').get());
  await assertFails(db.doc('companies/comp-carelon/sync_state/directory').get());
  await assertFails(db.doc('companies/comp-carelon/sync_state/attendance').get());

  await assertFails(
    db.doc('users/user-1').set({
      userId: 'user-1',
      displayName: 'Anon',
      activeCompanyId: 'comp-carelon',
      activeCompanyCode: 'CARELONDTSS',
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test('2. Collection list enumeration is denied on core collections; Super Admin lists only backup/audit/device telemetry', async () => {
  const superDb = authDb('super-uid', {
    email: SUPER_ADMIN_EMAIL,
    email_verified: true,
  });
  const regularAdminDb = authDb('carelon-admin-uid', {
    email: 'carelon.admin@gmail.com',
    email_verified: true,
  });

  await assertFails(superDb.collection('users').get());
  await assertFails(superDb.collection('company_codes').get());
  await assertFails(superDb.collection('companies').get());
  await assertFails(superDb.collection('companies/comp-carelon/members').get());
  await assertFails(superDb.collection('companies/comp-carelon/sync_state').get());

  // Regular Admin CANNOT list Super Admin backup snapshots or sync audit logs
  await assertFails(regularAdminDb.collection('system_backups').get());
  await assertFails(regularAdminDb.collection('system_sync_audit').get());
  await assertFails(regularAdminDb.collection('companies/comp-carelon/device_sync').get());

  // Verified Super Admin CAN list centralized backups, audit logs, and company device sync monitor
  await assertSucceeds(superDb.collection('system_backups').get());
  await assertSucceeds(superDb.collection('system_sync_audit').get());
  await assertSucceeds(superDb.collection('companies/comp-carelon/device_sync').get());
});

test('3. /users/{userId} enforces strict owner isolation, schema allowlist, immutable createdAt, and timestamp bounds', async () => {
  const aliceDb = authDb('alice-uid');
  const bobDb = authDb('bob-uid');
  const created = pastDate(5000);

  await assertSucceeds(
    aliceDb.doc('users/alice-uid').set({
      userId: 'alice-uid',
      displayName: 'Alice Carelon',
      activeCompanyId: 'comp-carelon',
      activeCompanyCode: 'CARELONDTSS',
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(aliceDb.doc('users/alice-uid').get());
  await assertFails(bobDb.doc('users/alice-uid').get());
  await assertFails(
    bobDb.doc('users/alice-uid').update({
      displayName: 'Hacked',
      updatedAt: pastDate(1000),
    })
  );

  await assertFails(
    bobDb.doc('users/bob-uid').set({
      userId: 'bob-uid',
      displayName: 'Bob',
      activeCompanyId: 'comp-carelon',
      activeCompanyCode: 'CARELONDTSS',
      createdAt: created,
      updatedAt: created,
      isAdmin: true,
    })
  );

  await assertFails(
    aliceDb.doc('users/alice-uid').update({
      displayName: 'Alice Future',
      updatedAt: futureDate(),
    })
  );

  await assertFails(
    aliceDb.doc('users/alice-uid').update({
      createdAt: pastDate(1000),
      updatedAt: pastDate(500),
    })
  );

  await assertSucceeds(
    aliceDb.doc('users/alice-uid').update({
      displayName: 'Alice Updated',
      updatedAt: pastDate(500),
    })
  );
});

test('4. Super Admin centralized backup config, snapshots, and audit logs are strictly inaccessible to Regular Admins, Supervisors, Staff, and unverified spoofs', async () => {
  const superDb = authDb('super-uid', {
    email: SUPER_ADMIN_EMAIL,
    email_verified: true,
  });
  const spoofSuperDb = authDb('spoof-uid', {
    email: SUPER_ADMIN_EMAIL,
    email_verified: false,
  });
  const regularAdminDb = authDb('company-admin-uid', {
    email: 'admin.carelon@gmail.com',
    email_verified: true,
  });
  const staffDb = authDb('staff-uid', {
    email: 'staff.carelon@gmail.com',
    email_verified: true,
  });
  const ts = pastDate(5000);

  // Regular Admin, Staff, and unverified spoof CANNOT create or read /system_config/super_admin_backup
  const validBackupConfig = {
    primarySuperAdminEmail: SUPER_ADMIN_EMAIL,
    backupEnabled: true,
    autoBackupIntervalHours: 24,
    retentionCount: 10,
    lastBackupAtMillis: Date.now() - 5000,
    lastBackupStatus: 'SUCCESS',
    lastBackupId: 'bkp-carelon-1',
    lastSyncAtMillis: Date.now() - 2000,
    updatedByUid: 'super-uid',
    createdAt: ts,
    updatedAt: ts,
  };

  await assertFails(
    regularAdminDb.doc('system_config/super_admin_backup').set({
      ...validBackupConfig,
      updatedByUid: 'company-admin-uid',
    })
  );
  await assertFails(
    spoofSuperDb.doc('system_config/super_admin_backup').set({
      ...validBackupConfig,
      updatedByUid: 'spoof-uid',
    })
  );

  // Verified Primary Super Admin CAN create, read, and update centralized backup config
  await assertSucceeds(superDb.doc('system_config/super_admin_backup').set(validBackupConfig));
  await assertSucceeds(superDb.doc('system_config/super_admin_backup').get());

  // Regular Admin and Staff CANNOT read or replace the Super Admin backup email!
  await assertFails(regularAdminDb.doc('system_config/super_admin_backup').get());
  await assertFails(staffDb.doc('system_config/super_admin_backup').get());
  await assertFails(
    regularAdminDb.doc('system_config/super_admin_backup').update({
      primarySuperAdminEmail: 'admin.carelon@gmail.com',
      updatedByUid: 'company-admin-uid',
      updatedAt: pastDate(500),
    })
  );

  // Verified Super Admin creates a SHA-256 verified company backup snapshot
  const backupDoc = {
    companyId: 'comp-carelon',
    companyCode: 'CARELONDTSS',
    companyName: 'Carelon',
    triggerType: 'MANUAL',
    status: 'VERIFIED',
    checksumSha256: SAMPLE_SHA256,
    supervisorCount: 2,
    shiftMobileCount: 1,
    staffCount: 5,
    attendanceCount: 3,
    supervisorsPayload: [{ id: 'sup-1', fullName: 'Rajesh', phoneNumber: '+919876543210' }],
    directoryPayload: [{ id: 'emp-1', employeeCode: 'EMP001', fullName: 'Asha' }],
    attendancePayload: [{ id: 'att-1', employeeCode: 'EMP001', status: 'ACTIVE' }],
    themePayload: { activeMode: 'DUTY', festivalThemeKey: 'DEFAULT' },
    geofencePayload: { name: 'Carelon Campus', latitude: 17.4486, longitude: 78.3908, radiusMeters: 300 },
    superAdminEmail: SUPER_ADMIN_EMAIL,
    createdByUid: 'super-uid',
    createdAt: ts,
    updatedAt: ts,
  };

  await assertSucceeds(superDb.doc('system_backups/bkp-carelon-1').set(backupDoc));
  await assertSucceeds(superDb.doc('system_backups/bkp-carelon-1').get());

  // Regular Admin & Staff CANNOT read, forge, or delete backups
  await assertFails(regularAdminDb.doc('system_backups/bkp-carelon-1').get());
  await assertFails(staffDb.doc('system_backups/bkp-carelon-1').get());
  await assertFails(regularAdminDb.doc('system_backups/bkp-carelon-1').delete());

  // Checksum immutability enforced even for Super Admin
  await assertFails(
    superDb.doc('system_backups/bkp-carelon-1').update({
      checksumSha256: 'b'.repeat(64),
      updatedAt: pastDate(500),
    })
  );

  // Marking backup as RESTORED by Super Admin succeeds
  await assertSucceeds(
    superDb.doc('system_backups/bkp-carelon-1').update({
      status: 'RESTORED',
      updatedAt: pastDate(500),
    })
  );

  // Super Admin audit log write/read succeeds; non-Super Admin strictly denied
  const auditDoc = {
    companyId: 'comp-carelon',
    companyName: 'Carelon',
    eventType: 'BACKUP_CREATED',
    severity: 'INFO',
    resolved: true,
    deviceId: 'dev-super-1',
    summary: 'Verified backup created for Carelon',
    superAdminEmail: SUPER_ADMIN_EMAIL,
    actorUid: 'super-uid',
    createdAt: ts,
    updatedAt: ts,
  };
  await assertSucceeds(superDb.doc('system_sync_audit/aud-1').set(auditDoc));
  await assertFails(regularAdminDb.doc('system_sync_audit/aud-1').get());
  await assertFails(staffDb.doc('system_sync_audit/aud-1').get());
});

test('5. Multi-device sync works across different Google accounts under the same company code while isolating companies', async () => {
  const superDb = authDb('super-uid', { email: SUPER_ADMIN_EMAIL, email_verified: true });
  const carelonAdminPhone3Db = authDb('carelon-admin-phone3', { email: 'admin.carelon@gmail.com', email_verified: true });
  const carelonStaffPhone2Db = authDb('carelon-staff-phone2', { email: 'staff.carelon@gmail.com', email_verified: true });
  const companyBStaffDb = authDb('beta-staff-phone4', { email: 'staff.beta@gmail.com', email_verified: true });
  const ts = pastDate(5000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore(DATABASE_ID);
    await adminDb.doc('companies/comp-carelon').set({
      companyCode: 'CARELONDTSS',
      companyName: 'Carelon',
      companyStatus: 'ACTIVE',
      ownerUid: 'super-uid',
      createdAt: ts,
      updatedAt: ts,
    });
    await adminDb.doc('companies/comp-carelon/members/carelon-admin-phone3').set({
      userId: 'carelon-admin-phone3',
      companyId: 'comp-carelon',
      companyCode: 'CARELONDTSS',
      syncRole: 'ADMIN',
      createdAt: ts,
      updatedAt: ts,
    });
    await adminDb.doc('companies/comp-carelon/members/carelon-staff-phone2').set({
      userId: 'carelon-staff-phone2',
      companyId: 'comp-carelon',
      companyCode: 'CARELONDTSS',
      syncRole: 'MEMBER',
      createdAt: ts,
      updatedAt: ts,
    });
    await adminDb.doc('companies/comp-beta').set({
      companyCode: 'BETACORP2026',
      companyName: 'Company B',
      companyStatus: 'ACTIVE',
      ownerUid: 'super-uid',
      createdAt: ts,
      updatedAt: ts,
    });
    await adminDb.doc('companies/comp-beta/members/beta-staff-phone4').set({
      userId: 'beta-staff-phone4',
      companyId: 'comp-beta',
      companyCode: 'BETACORP2026',
      syncRole: 'MEMBER',
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // Phone 3 (Carelon Admin with personal Google account) updates Supervisors & Directory
  await assertSucceeds(
    carelonAdminPhone3Db.doc('companies/comp-carelon/sync_state/supervisors').set({
      companyId: 'comp-carelon',
      records: [{ id: 'sup-1', fullName: 'Rajesh Kumar', phoneNumber: '+919876543210', contactType: 'SUPERVISOR' }],
      revision: 1,
      updatedByCode: 'ADM_CARELON',
      updatedByUid: 'carelon-admin-phone3',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Phone 2 (Staff with personal Google account) reads Carelon supervisors & publishes own attendance sync
  await assertSucceeds(carelonStaffPhone2Db.doc('companies/comp-carelon/sync_state/supervisors').get());
  await assertSucceeds(
    carelonStaffPhone2Db.doc('companies/comp-carelon/sync_state/attendance').set({
      companyId: 'comp-carelon',
      records: [{ id: 'att-emp001-1', employeeId: 'emp-1', employeeCode: 'EMP001', status: 'ACTIVE', updatedAtMillis: Date.now() }],
      revision: 1,
      updatedByCode: 'EMP001',
      updatedByUid: 'carelon-staff-phone2',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Phone 3 (Admin) & Phone 1 (Super Admin) both read Phone 2's synced attendance immediately
  await assertSucceeds(carelonAdminPhone3Db.doc('companies/comp-carelon/sync_state/attendance').get());
  await assertSucceeds(superDb.doc('companies/comp-carelon/sync_state/attendance').get());

  // Phone 2 (Staff) still CANNOT modify protected Supervisors or Festival Theme
  await assertFails(
    carelonStaffPhone2Db.doc('companies/comp-carelon/sync_state/supervisors').update({
      records: [],
      revision: 2,
      updatedByCode: 'EMP001',
      updatedByUid: 'carelon-staff-phone2',
      updatedAt: pastDate(500),
    })
  );

  // Device sync heartbeat: Phone 2 registers its own status; Super Admin monitors it; Phone 3 cannot spoof Phone 2
  await assertSucceeds(
    carelonStaffPhone2Db.doc('companies/comp-carelon/device_sync/dev-phone2').set({
      deviceId: 'dev-phone2',
      userId: 'carelon-staff-phone2',
      companyId: 'comp-carelon',
      companyCode: 'CARELONDTSS',
      portalRole: 'STAFF',
      deviceModel: 'Pixel 8',
      syncState: 'SYNCED',
      pendingCount: 0,
      lastSyncedAtMillis: Date.now() - 1000,
      lastError: '',
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(superDb.doc('companies/comp-carelon/device_sync/dev-phone2').get());
  await assertFails(carelonAdminPhone3Db.doc('companies/comp-carelon/device_sync/dev-phone2').get());

  // Company B Staff CANNOT read or write Carelon attendance, supervisors, or device_sync
  await assertFails(companyBStaffDb.doc('companies/comp-carelon/sync_state/attendance').get());
  await assertFails(companyBStaffDb.doc('companies/comp-carelon/sync_state/supervisors').get());
  await assertFails(companyBStaffDb.doc('companies/comp-carelon/device_sync/dev-phone2').get());
});

const crypto = require('node:crypto');
const assert = require('node:assert/strict');

function deriveRoleProof(companyId, companyCode, role) {
  const material = `kvworkplace-role-proof-v1|${companyId}|${companyCode.toUpperCase()}|${role.toUpperCase()}`;
  return crypto.createHash('sha256').update(material, 'utf8').digest('hex').slice(0, 48);
}

async function seedMultiDeviceCarelonAndBeta(ts) {
  const adminProof = deriveRoleProof('comp-carelon', 'CARELONDTSS', 'ADMIN');
  const supervisorProof = deriveRoleProof('comp-carelon', 'CARELONDTSS', 'SUPERVISOR');

  const superDb = authDb('phone-a-super', { email: SUPER_ADMIN_EMAIL, email_verified: true });
  const adminDb = authDb('phone-b-admin', { email: 'admin.carelon@gmail.com', email_verified: true });
  const supervisorDb = authDb('phone-c-sup', { email: 'sup.carelon@gmail.com', email_verified: true });
  const staffDb = authDb('phone-d-staff', { email: 'staff.carelon@gmail.com', email_verified: true });
  const betaDb = authDb('phone-e-beta', { email: 'admin.beta@gmail.com', email_verified: true });

  // Phone A (Super Admin) creates Carelon & Company B centralized workspaces with role proofs
  await assertSucceeds(
    superDb.doc('companies/comp-carelon').set({
      companyCode: 'CARELONDTSS',
      companyName: 'Carelon',
      companyStatus: 'ACTIVE',
      ownerUid: 'phone-a-super',
      adminRoleProof: adminProof,
      supervisorRoleProof: supervisorProof,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    superDb.doc('companies/comp-beta').set({
      companyCode: 'BETACORP2026',
      companyName: 'Beta Facilities',
      companyStatus: 'ACTIVE',
      ownerUid: 'phone-a-super',
      adminRoleProof: deriveRoleProof('comp-beta', 'BETACORP2026', 'ADMIN'),
      supervisorRoleProof: deriveRoleProof('comp-beta', 'BETACORP2026', 'SUPERVISOR'),
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Different personal Google accounts enroll under Carelon with verified role proofs
  await assertSucceeds(
    adminDb.doc('companies/comp-carelon/members/phone-b-admin').set({
      userId: 'phone-b-admin',
      companyId: 'comp-carelon',
      companyCode: 'CARELONDTSS',
      syncRole: 'ADMIN',
      roleProof: adminProof,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    supervisorDb.doc('companies/comp-carelon/members/phone-c-sup').set({
      userId: 'phone-c-sup',
      companyId: 'comp-carelon',
      companyCode: 'CARELONDTSS',
      syncRole: 'SUPERVISOR',
      roleProof: supervisorProof,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    staffDb.doc('companies/comp-carelon/members/phone-d-staff').set({
      userId: 'phone-d-staff',
      companyId: 'comp-carelon',
      companyCode: 'CARELONDTSS',
      syncRole: 'MEMBER',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Phone E enrolls in Company B as ADMIN
  await assertSucceeds(
    betaDb.doc('companies/comp-beta/members/phone-e-beta').set({
      userId: 'phone-e-beta',
      companyId: 'comp-beta',
      companyCode: 'BETACORP2026',
      syncRole: 'ADMIN',
      roleProof: deriveRoleProof('comp-beta', 'BETACORP2026', 'ADMIN'),
      createdAt: ts,
      updatedAt: ts,
    })
  );

  return { superDb, adminDb, supervisorDb, staffDb, betaDb, adminProof, supervisorProof };
}

test('Test A – Duty Mode: Admin updates Duty Mode on Phone B; Phones A, C, and D immediately read updated Special/Festival mode', async () => {
  const ts = pastDate(5000);
  const { superDb, adminDb, supervisorDb, staffDb } = await seedMultiDeviceCarelonAndBeta(ts);

  // Initial Normal / DUTY mode published by Phone A (Super Admin)
  await assertSucceeds(
    superDb.doc('companies/comp-carelon/sync_state/theme').set({
      companyId: 'comp-carelon',
      companyName: 'Carelon',
      activeMode: 'DUTY',
      supervisorDutyPhotoAccess: true,
      festivalEventTitle: '',
      festivalThemeKey: 'DEFAULT',
      updatedByCode: 'SUPER_ADMIN',
      updatedByName: 'Super Admin',
      updatedByUid: 'phone-a-super',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Phone B (Admin) switches Duty Mode from Normal (DUTY) to Special (FESTIVAL)
  await assertSucceeds(
    adminDb.doc('companies/comp-carelon/sync_state/theme').update({
      activeMode: 'FESTIVAL',
      festivalEventTitle: 'Annual Safety & Quality Week',
      festivalThemeKey: 'DIWALI_GOLD',
      updatedByCode: 'ADM_CARELON',
      updatedByName: 'Carelon Admin',
      updatedByUid: 'phone-b-admin',
      updatedAt: pastDate(1000),
    })
  );

  // Phones A (Super Admin), C (Supervisor), and D (Staff) all read the updated mode from centralized DB
  const snapA = await assertSucceeds(superDb.doc('companies/comp-carelon/sync_state/theme').get());
  const snapC = await assertSucceeds(supervisorDb.doc('companies/comp-carelon/sync_state/theme').get());
  const snapD = await assertSucceeds(staffDb.doc('companies/comp-carelon/sync_state/theme').get());

  assert.equal(snapA.data().activeMode, 'FESTIVAL');
  assert.equal(snapC.data().activeMode, 'FESTIVAL');
  assert.equal(snapD.data().activeMode, 'FESTIVAL');
  assert.equal(snapD.data().festivalEventTitle, 'Annual Safety & Quality Week');

  // Phone D (Staff) CANNOT tamper with Duty Mode
  await assertFails(
    staffDb.doc('companies/comp-carelon/sync_state/theme').update({
      activeMode: 'DUTY',
      updatedByUid: 'phone-d-staff',
      updatedAt: pastDate(500),
    })
  );
});

test('Test B – Supervisor Details & Weekly Roster: Super Admin updates Supervisor Name, Shift Timing & Roster; Phones B, C, D read updates', async () => {
  const ts = pastDate(5000);
  const { superDb, adminDb, supervisorDb, staffDb } = await seedMultiDeviceCarelonAndBeta(ts);

  // Phone A (Super Admin) updates Supervisor Name & Shift Timing
  await assertSucceeds(
    superDb.doc('companies/comp-carelon/sync_state/supervisors').set({
      companyId: 'comp-carelon',
      records: [
        {
          id: 'sup-1',
          fullName: 'Vikram Sharma',
          roleTitle: 'Lead Floor Supervisor',
          phoneNumber: '+919876543210',
          shiftName: '2nd Shift',
          shiftWindow: '14:00 - 22:00',
          contactType: 'SUPERVISOR',
        },
      ],
      revision: 2,
      updatedByCode: 'SUPER_ADMIN',
      updatedByUid: 'phone-a-super',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Phone A (Super Admin) publishes Weekly Roster + Daily Shift Roster
  await assertSucceeds(
    superDb.doc('companies/comp-carelon/sync_state/weekly_rosters').set({
      companyId: 'comp-carelon',
      weeklyRosters: [{ id: 'wk-2026-w49', weekLabel: 'Dec 01 - Dec 07', status: 'PUBLISHED' }],
      weeklyEntries: [{ id: 'we-1', rosterId: 'wk-2026-w49', employeeCode: 'EMP101', shiftCode: 'S2' }],
      dailyRosters: [{ id: 'dr-1', employeeCode: 'EMP101', shiftWindow: '14:00 - 22:00', floorName: 'Floor 3' }],
      revision: 1,
      updatedByCode: 'SUPER_ADMIN',
      updatedByUid: 'phone-a-super',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Phones B (Admin), C (Supervisor), and D (Staff) all read the updated supervisor & roster state
  for (const [label, db] of [['Phone B', adminDb], ['Phone C', supervisorDb], ['Phone D', staffDb]]) {
    const supSnap = await assertSucceeds(db.doc('companies/comp-carelon/sync_state/supervisors').get());
    assert.equal(supSnap.data().records[0].fullName, 'Vikram Sharma', `${label} supervisor name mismatch`);
    assert.equal(supSnap.data().records[0].shiftWindow, '14:00 - 22:00', `${label} shift window mismatch`);

    const rosterSnap = await assertSucceeds(db.doc('companies/comp-carelon/sync_state/weekly_rosters').get());
    assert.equal(rosterSnap.data().weeklyRosters[0].status, 'PUBLISHED', `${label} roster status mismatch`);
    assert.equal(rosterSnap.data().dailyRosters[0].shiftWindow, '14:00 - 22:00', `${label} daily roster mismatch`);
  }
});

test('Test C – Staff Photo Upload: Staff uploads real cloud photo bytes + metadata on Phone D; Supervisor (Phone C) & Admin (Phones B & A) read actual photo', async () => {
  const ts = pastDate(5000);
  const { superDb, adminDb, supervisorDb, staffDb, betaDb } = await seedMultiDeviceCarelonAndBeta(ts);

  // Compact valid JPEG header + bytes encoded as Base64
  const fakeJpegBytes = Buffer.from('ffd8ffe000104a46494600010101004800480000ffd9', 'hex');
  const imageBase64 = fakeJpegBytes.toString('base64');
  const mediaId = 'img-carelon-floor3-001';

  // Step 1: Phone D (Staff) uploads actual image bytes to /companies/comp-carelon/media/{mediaId}
  await assertSucceeds(
    staffDb.doc(`companies/comp-carelon/media/${mediaId}`).set({
      mediaId,
      companyId: 'comp-carelon',
      category: 'INSPECTION_PHOTO',
      mimeType: 'image/jpeg',
      imageBase64,
      sizeBytes: fakeJpegBytes.length,
      employeeCode: 'EMP101',
      employeeName: 'Asha Devi',
      floorName: 'Floor 3 - North Wing',
      uploadedByUid: 'phone-d-staff',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Step 2: Phone D (Staff) saves linked Duty/Inspection Photo record in /companies/comp-carelon/duty_photos/{photoId}
  await assertSucceeds(
    staffDb.doc('companies/comp-carelon/duty_photos/photo-insp-001').set({
      id: 'photo-insp-001',
      companyId: 'comp-carelon',
      companyName: 'Carelon',
      employeeId: 'emp-101',
      employeeCode: 'EMP101',
      employeeName: 'Asha Devi',
      dateKey: '2026-12-03',
      siteName: 'Carelon Campus',
      building: 'Tower A',
      floorName: 'Floor 3 - North Wing',
      workArea: 'Restroom Bay 2',
      activityCategory: 'Deep Cleaning Inspection',
      notes: 'Sanitized and mopped completely',
      cloudMediaId: mediaId,
      capturedAtMillis: Date.now() - 2000,
      uploadedByUid: 'phone-d-staff',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Step 3: Supervisor (Phone C), Admin (Phone B), and Super Admin (Phone A) list duty photos and download actual image bytes
  for (const [label, db] of [['Phone C Supervisor', supervisorDb], ['Phone B Admin', adminDb], ['Phone A SuperAdmin', superDb]]) {
    const listSnap = await assertSucceeds(db.collection('companies/comp-carelon/duty_photos').get());
    assert.equal(listSnap.size, 1, `${label} should see uploaded duty photo`);
    const photoDoc = listSnap.docs[0].data();
    assert.equal(photoDoc.employeeCode, 'EMP101');
    assert.equal(photoDoc.cloudMediaId, mediaId);

    const mediaSnap = await assertSucceeds(db.doc(`companies/comp-carelon/media/${photoDoc.cloudMediaId}`).get());
    assert.equal(mediaSnap.data().imageBase64, imageBase64, `${label} should decode identical cloud image bytes`);
  }

  // Step 4: Media is immutable (no overwrite) and strictly inaccessible to Company B (Phone E)
  await assertFails(
    staffDb.doc(`companies/comp-carelon/media/${mediaId}`).update({
      imageBase64: Buffer.from('tampered-bytes-1234567890').toString('base64'),
      updatedAt: pastDate(500),
    })
  );
  await assertFails(betaDb.doc(`companies/comp-carelon/media/${mediaId}`).get());
  await assertFails(betaDb.collection('companies/comp-carelon/duty_photos').get());
});

test('Test D – Early Logout Request Workflow: Staff submits PENDING, self-approval & role escalation DENIED, Supervisor clarifies, Admin approves, Staff reads APPROVED', async () => {
  const ts = pastDate(5000);
  const { adminDb, supervisorDb, staffDb } = await seedMultiDeviceCarelonAndBeta(ts);

  // Security check: Staff CANNOT escalate their own membership to ADMIN without valid adminRoleProof
  await assertFails(
    staffDb.doc('companies/comp-carelon/members/phone-d-staff').update({
      syncRole: 'ADMIN',
      roleProof: 'forged-invalid-proof-000000000000',
      updatedAt: pastDate(1000),
    })
  );

  const reqRefPath = 'companies/comp-carelon/requests/req-el-001';

  // Step 1: Phone D (Staff) submits Early Logout Request (must start as PENDING)
  await assertSucceeds(
    staffDb.doc(reqRefPath).set({
      id: 'req-el-001',
      companyId: 'comp-carelon',
      ticketCode: 'EL-1001',
      requestType: 'EARLY_LOGOUT',
      status: 'PENDING',
      requesterUid: 'phone-d-staff',
      employeeId: 'emp-101',
      employeeCode: 'EMP101',
      employeeName: 'Asha Devi',
      requesterRole: 'EMPLOYEE',
      floorName: 'Floor 3',
      shiftId: 'shift-101-dec03',
      title: 'Early Logout - Medical Emergency',
      reason: 'Family hospital visit requested by home',
      category: 'EARLY_LOGOUT',
      priority: 'HIGH',
      approverRemarks: '',
      decidedByCode: '',
      decidedByName: '',
      decidedByRole: '',
      decidedAtMillis: 0,
      requestedAtMillis: Date.now() - 3000,
      approvalHistory: [
        {
          action: 'SUBMITTED',
          actorCode: 'EMP101',
          actorName: 'Asha Devi',
          actorRole: 'EMPLOYEE',
          remarks: 'Family hospital visit requested by home',
          timestampMillis: Date.now() - 3000,
        },
      ],
      updatedByUid: 'phone-d-staff',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Step 2: Staff CANNOT self-approve their own Early Logout request!
  await assertFails(
    staffDb.doc(reqRefPath).update({
      status: 'APPROVED',
      approverRemarks: 'Self approved',
      decidedByCode: 'EMP101',
      decidedByName: 'Asha Devi',
      decidedByRole: 'EMPLOYEE',
      decidedAtMillis: Date.now() - 2000,
      updatedByUid: 'phone-d-staff',
      updatedAt: pastDate(2000),
    })
  );

  // Step 3: Supervisor (Phone C) sees request automatically & requests clarification
  const supList = await assertSucceeds(supervisorDb.collection('companies/comp-carelon/requests').get());
  assert.equal(supList.size, 1);
  assert.equal(supList.docs[0].data().status, 'PENDING');

  await assertSucceeds(
    supervisorDb.doc(reqRefPath).update({
      status: 'CLARIFICATION_REQUIRED',
      approverRemarks: 'Please confirm floor handover to partner.',
      decidedByCode: 'SUP01',
      decidedByName: 'Vikram Sharma',
      decidedByRole: 'SUPERVISOR',
      decidedAtMillis: Date.now() - 1500,
      approvalHistory: [
        {
          action: 'SUBMITTED',
          actorCode: 'EMP101',
          actorName: 'Asha Devi',
          actorRole: 'EMPLOYEE',
          remarks: 'Family hospital visit requested by home',
          timestampMillis: Date.now() - 3000,
        },
        {
          action: 'CLARIFICATION_REQUIRED',
          actorCode: 'SUP01',
          actorName: 'Vikram Sharma',
          actorRole: 'SUPERVISOR',
          remarks: 'Please confirm floor handover to partner.',
          timestampMillis: Date.now() - 1500,
        },
      ],
      updatedByUid: 'phone-c-sup',
      updatedAt: pastDate(1500),
    })
  );

  // Step 4: Staff (Phone D) replies with handover confirmation -> returns to PENDING
  await assertSucceeds(
    staffDb.doc(reqRefPath).update({
      status: 'PENDING',
      reason: 'Handed over Floor 3 keys to EMP102 Ramesh.',
      approvalHistory: [
        {
          action: 'SUBMITTED',
          actorCode: 'EMP101',
          actorName: 'Asha Devi',
          actorRole: 'EMPLOYEE',
          remarks: 'Family hospital visit requested by home',
          timestampMillis: Date.now() - 3000,
        },
        {
          action: 'CLARIFICATION_REQUIRED',
          actorCode: 'SUP01',
          actorName: 'Vikram Sharma',
          actorRole: 'SUPERVISOR',
          remarks: 'Please confirm floor handover to partner.',
          timestampMillis: Date.now() - 1500,
        },
        {
          action: 'CLARIFICATION_REPLIED',
          actorCode: 'EMP101',
          actorName: 'Asha Devi',
          actorRole: 'EMPLOYEE',
          remarks: 'Handed over Floor 3 keys to EMP102 Ramesh.',
          timestampMillis: Date.now() - 1200,
        },
      ],
      updatedByUid: 'phone-d-staff',
      updatedAt: pastDate(1200),
    })
  );

  // Step 5: Admin (Phone B) approves the Early Logout request
  await assertSucceeds(
    adminDb.doc(reqRefPath).update({
      status: 'APPROVED',
      approverRemarks: 'Approved. Shift early logout unlocked.',
      decidedByCode: 'ADM_CARELON',
      decidedByName: 'Carelon Admin',
      decidedByRole: 'ADMIN',
      decidedAtMillis: Date.now() - 800,
      approvalHistory: [
        {
          action: 'SUBMITTED',
          actorCode: 'EMP101',
          actorName: 'Asha Devi',
          actorRole: 'EMPLOYEE',
          remarks: 'Family hospital visit requested by home',
          timestampMillis: Date.now() - 3000,
        },
        {
          action: 'CLARIFICATION_REQUIRED',
          actorCode: 'SUP01',
          actorName: 'Vikram Sharma',
          actorRole: 'SUPERVISOR',
          remarks: 'Please confirm floor handover to partner.',
          timestampMillis: Date.now() - 1500,
        },
        {
          action: 'CLARIFICATION_REPLIED',
          actorCode: 'EMP101',
          actorName: 'Asha Devi',
          actorRole: 'EMPLOYEE',
          remarks: 'Handed over Floor 3 keys to EMP102 Ramesh.',
          timestampMillis: Date.now() - 1200,
        },
        {
          action: 'APPROVED',
          actorCode: 'ADM_CARELON',
          actorName: 'Carelon Admin',
          actorRole: 'ADMIN',
          remarks: 'Approved. Shift early logout unlocked.',
          timestampMillis: Date.now() - 800,
        },
      ],
      updatedByUid: 'phone-b-admin',
      updatedAt: pastDate(800),
    })
  );

  // Step 6: Staff (Phone D) immediately sees APPROVED status and full 4-step approval history
  const staffSnap = await assertSucceeds(staffDb.doc(reqRefPath).get());
  assert.equal(staffSnap.data().status, 'APPROVED');
  assert.equal(staffSnap.data().decidedByRole, 'ADMIN');
  assert.equal(staffSnap.data().approvalHistory.length, 4);
});

test('Test E & F – Four distinct Google accounts collaborate on one centralized company DB and survive fresh session reload', async () => {
  const ts = pastDate(5000);
  const { superDb, adminDb, supervisorDb, staffDb } = await seedMultiDeviceCarelonAndBeta(ts);

  // Admin writes duty policy & org structure
  await assertSucceeds(
    adminDb.doc('companies/comp-carelon/sync_state/duty_policy').set({
      companyId: 'comp-carelon',
      policyPayload: { restrictionsEnabled: true, allowEmergencyUnlock: true },
      allowedAppsPayload: [{ packageName: 'com.whatsapp', label: 'WhatsApp', enabled: true }],
      movementSettingsPayload: { idleThresholdMinutes: 15, trackingEnabled: true },
      revision: 1,
      updatedByCode: 'ADM_CARELON',
      updatedByUid: 'phone-b-admin',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Staff submits a cleaning complaint with Before photo media ID
  await assertSucceeds(
    staffDb.doc('companies/comp-carelon/complaints/cmp-001').set({
      id: 'cmp-001',
      companyId: 'comp-carelon',
      ticketCode: 'CMP-1001',
      zoneId: 'zone-f3-north',
      qrCode: 'QR-F3-NORTH',
      building: 'Tower A',
      floorName: 'Floor 3',
      wing: 'North',
      areaName: 'Pantry',
      category: 'Spill Cleanup',
      description: 'Coffee spill near vending machine',
      priority: 'HIGH',
      status: 'OPEN',
      reportedById: 'emp-101',
      reportedByCode: 'EMP101',
      reportedByName: 'Asha Devi',
      beforeCloudMediaId: 'img-before-001',
      afterCloudMediaId: '',
      assignedEmployeeId: '',
      assignedEmployeeCode: '',
      assignedEmployeeName: '',
      completionRemarks: '',
      rejectionRemarks: '',
      verifiedByName: '',
      reportedAtMillis: Date.now() - 4000,
      dueAtMillis: Date.now() + 1800000,
      acceptedAtMillis: 0,
      startedAtMillis: 0,
      completedAtMillis: 0,
      verifiedAtMillis: 0,
      updatedByUid: 'phone-d-staff',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Supervisor verifies/updates complaint in real time
  await assertSucceeds(
    supervisorDb.doc('companies/comp-carelon/complaints/cmp-001').update({
      status: 'ASSIGNED',
      assignedEmployeeId: 'emp-102',
      assignedEmployeeCode: 'EMP102',
      assignedEmployeeName: 'Ramesh',
      updatedByUid: 'phone-c-sup',
      updatedAt: pastDate(1000),
    })
  );

  // Simulate app restart / fresh authenticated session on Phone D (same Google account, brand-new context)
  const freshStaffSessionDb = authDb('phone-d-staff', { email: 'staff.carelon@gmail.com', email_verified: true });
  const reloadedPolicy = await assertSucceeds(freshStaffSessionDb.doc('companies/comp-carelon/sync_state/duty_policy').get());
  const reloadedComplaint = await assertSucceeds(freshStaffSessionDb.doc('companies/comp-carelon/complaints/cmp-001').get());
  const superCheck = await assertSucceeds(superDb.doc('companies/comp-carelon/complaints/cmp-001').get());

  assert.equal(reloadedPolicy.data().policyPayload.restrictionsEnabled, true);
  assert.equal(reloadedComplaint.data().status, 'ASSIGNED');
  assert.equal(superCheck.data().assignedEmployeeCode, 'EMP102');
});

test('Test G – Strict Multi-Company Isolation: Company B Admin (Phone E) is DENIED reading/listing/writing all Carelon operational data', async () => {
  const ts = pastDate(5000);
  const { adminDb, staffDb, betaDb } = await seedMultiDeviceCarelonAndBeta(ts);

  // Seed Carelon org_structure and floor_deployments
  await assertSucceeds(
    adminDb.doc('companies/comp-carelon/sync_state/org_structure').set({
      companyId: 'comp-carelon',
      buildings: [{ id: 'b-1', name: 'Tower A' }],
      orgFloors: [{ id: 'f-1', name: 'Floor 3' }],
      dynamicFloors: [],
      masterOptions: [],
      shiftConfigs: [{ id: 's-1', name: '1st Shift' }],
      zones: [],
      categories: [],
      revision: 1,
      updatedByCode: 'ADM_CARELON',
      updatedByUid: 'phone-b-admin',
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    staffDb.doc('companies/comp-carelon/sync_state/floor_deployments').set({
      companyId: 'comp-carelon',
      assignments: [{ id: 'asg-1', employeeCode: 'EMP101', floorName: 'Floor 3' }],
      qrScans: [{ id: 'qr-1', employeeCode: 'EMP101', qrCode: 'QR-F3' }],
      revision: 1,
      updatedByCode: 'EMP101',
      updatedByUid: 'phone-d-staff',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Company B Admin (Phone E) MUST be DENIED across EVERY Carelon document & collection
  await assertFails(betaDb.doc('companies/comp-carelon').get());
  await assertFails(betaDb.doc('companies/comp-carelon/sync_state/theme').get());
  await assertFails(betaDb.doc('companies/comp-carelon/sync_state/supervisors').get());
  await assertFails(betaDb.doc('companies/comp-carelon/sync_state/duty_policy').get());
  await assertFails(betaDb.doc('companies/comp-carelon/sync_state/org_structure').get());
  await assertFails(betaDb.doc('companies/comp-carelon/sync_state/weekly_rosters').get());
  await assertFails(betaDb.doc('companies/comp-carelon/sync_state/floor_deployments').get());
  await assertFails(betaDb.collection('companies/comp-carelon/duty_photos').get());
  await assertFails(betaDb.collection('companies/comp-carelon/complaints').get());
  await assertFails(betaDb.collection('companies/comp-carelon/requests').get());
  await assertFails(betaDb.doc('companies/comp-carelon/media/img-carelon-floor3-001').get());

  // Cross-company write attempt by Company B Admin is also DENIED
  await assertFails(
    betaDb.doc('companies/comp-carelon/sync_state/org_structure').update({
      revision: 99,
      updatedByUid: 'phone-e-beta',
      updatedAt: pastDate(500),
    })
  );
});

test('Test H – Live Admin-to-Staff Broadcast Communication, Supervisor Shift Reports & Device Heartbeat First-Read', async () => {
  const ts = pastDate(5000);
  const { adminDb, supervisorDb, staffDb, betaDb } = await seedMultiDeviceCarelonAndBeta(ts);

  // 1. Fresh Staff phone reads non-existent device_sync doc before first heartbeat (MUST succeed without PERMISSION_DENIED)
  const freshHeartbeatSnap = await assertSucceeds(
    staffDb.doc('companies/comp-carelon/device_sync/DEV-NEW-STAFF_phone-d').get()
  );
  assert.equal(freshHeartbeatSnap.exists, false);

  // 2. Admin (Phone B) publishes Live Broadcast communication event -> Staff (Phone D) & Supervisor (Phone C) read it
  await assertSucceeds(
    adminDb.doc('companies/comp-carelon/sync_state/live_broadcast').set({
      companyId: 'comp-carelon',
      eventId: 'evt-duty-mode-01',
      module: 'WORKPLACE_MODE',
      title: 'Workplace Mode Updated',
      message: 'Admin switched Carelon to Festival Mode (Annual Celebration).',
      actorName: 'Carelon Admin',
      actorRole: 'ADMIN',
      eventTimestampMillis: Date.now(),
      recentEvents: [
        {
          eventId: 'evt-duty-mode-01',
          module: 'WORKPLACE_MODE',
          title: 'Workplace Mode Updated',
          message: 'Admin switched Carelon to Festival Mode (Annual Celebration).',
          actorName: 'Carelon Admin',
          timestampMillis: Date.now(),
        },
      ],
      revision: 1,
      updatedByCode: 'ADM_CARELON',
      updatedByUid: 'phone-b-admin',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  const staffBroadcastSnap = await assertSucceeds(
    staffDb.doc('companies/comp-carelon/sync_state/live_broadcast').get()
  );
  assert.equal(staffBroadcastSnap.data().title, 'Workplace Mode Updated');
  assert.equal(staffBroadcastSnap.data().module, 'WORKPLACE_MODE');

  // Staff CANNOT forge Admin broadcast announcements; Beta company CANNOT read Carelon broadcasts
  await assertFails(
    staffDb.doc('companies/comp-carelon/sync_state/live_broadcast').update({
      title: 'Forged Notice',
      updatedByUid: 'phone-d-staff',
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    betaDb.doc('companies/comp-carelon/sync_state/live_broadcast').get()
  );

  // 3. Supervisor/Admin publishes Supervisor Shift Reports -> Staff reads live On-Duty board
  await assertSucceeds(
    supervisorDb.doc('companies/comp-carelon/sync_state/supervisor_shift_reports').set({
      companyId: 'comp-carelon',
      reports: [
        {
          id: 'rep-1',
          companyId: 'comp-carelon',
          supervisorCode: 'SUP01',
          supervisorName: 'Ananya Rao',
          reportedShiftName: '1st Shift',
          status: 'ON_DUTY',
          rosterDate: '2026-12-04',
        },
      ],
      revision: 1,
      updatedByCode: 'SUP01',
      updatedByUid: 'phone-c-sup',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  const staffShiftBoardSnap = await assertSucceeds(
    staffDb.doc('companies/comp-carelon/sync_state/supervisor_shift_reports').get()
  );
  assert.equal(staffShiftBoardSnap.data().reports[0].supervisorName, 'Ananya Rao');

  // Staff CANNOT alter Supervisor Shift Reports; Beta company CANNOT read
  await assertFails(
    staffDb.doc('companies/comp-carelon/sync_state/supervisor_shift_reports').update({
      revision: 2,
      updatedByUid: 'phone-d-staff',
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    betaDb.doc('companies/comp-carelon/sync_state/supervisor_shift_reports').get()
  );
});


test('Test H – Live Admin-to-Staff Broadcast Communication, Supervisor Shift Reports & Device Heartbeat First-Read', async () => {
  const ts = pastDate(5000);
  const { adminDb, supervisorDb, staffDb, betaDb } = await seedMultiDeviceCarelonAndBeta(ts);

  // 1. Fresh Staff phone reads non-existent device_sync doc before first heartbeat (MUST succeed without PERMISSION_DENIED)
  const freshHeartbeatSnap = await assertSucceeds(
    staffDb.doc('companies/comp-carelon/device_sync/DEV-NEW-STAFF_phone-d').get()
  );
  assert.equal(freshHeartbeatSnap.exists, false);

  // 2. Admin (Phone B) publishes Live Broadcast communication event -> Staff (Phone D) & Supervisor (Phone C) read it
  await assertSucceeds(
    adminDb.doc('companies/comp-carelon/sync_state/live_broadcast').set({
      companyId: 'comp-carelon',
      eventId: 'evt-duty-mode-01',
      module: 'WORKPLACE_MODE',
      title: 'Workplace Mode Updated',
      message: 'Admin switched Carelon to Festival Mode (Annual Celebration).',
      actorName: 'Carelon Admin',
      actorRole: 'ADMIN',
      eventTimestampMillis: Date.now(),
      recentEvents: [
        {
          eventId: 'evt-duty-mode-01',
          module: 'WORKPLACE_MODE',
          title: 'Workplace Mode Updated',
          message: 'Admin switched Carelon to Festival Mode (Annual Celebration).',
          actorName: 'Carelon Admin',
          timestampMillis: Date.now(),
        },
      ],
      revision: 1,
      updatedByCode: 'ADM_CARELON',
      updatedByUid: 'phone-b-admin',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  const staffBroadcastSnap = await assertSucceeds(
    staffDb.doc('companies/comp-carelon/sync_state/live_broadcast').get()
  );
  assert.equal(staffBroadcastSnap.data().title, 'Workplace Mode Updated');
  assert.equal(staffBroadcastSnap.data().module, 'WORKPLACE_MODE');

  // Staff CANNOT forge Admin broadcast announcements; Beta company CANNOT read Carelon broadcasts
  await assertFails(
    staffDb.doc('companies/comp-carelon/sync_state/live_broadcast').update({
      title: 'Forged Notice',
      updatedByUid: 'phone-d-staff',
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    betaDb.doc('companies/comp-carelon/sync_state/live_broadcast').get()
  );

  // 3. Supervisor/Admin publishes Supervisor Shift Reports -> Staff reads live On-Duty board
  await assertSucceeds(
    supervisorDb.doc('companies/comp-carelon/sync_state/supervisor_shift_reports').set({
      companyId: 'comp-carelon',
      reports: [
        {
          id: 'rep-1',
          companyId: 'comp-carelon',
          supervisorCode: 'SUP01',
          supervisorName: 'Ananya Rao',
          reportedShiftName: '1st Shift',
          status: 'ON_DUTY',
          rosterDate: '2026-12-04',
        },
      ],
      revision: 1,
      updatedByCode: 'SUP01',
      updatedByUid: 'phone-c-sup',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  const staffShiftBoardSnap = await assertSucceeds(
    staffDb.doc('companies/comp-carelon/sync_state/supervisor_shift_reports').get()
  );
  assert.equal(staffShiftBoardSnap.data().reports[0].supervisorName, 'Ananya Rao');

  // Staff CANNOT alter Supervisor Shift Reports; Beta company CANNOT read
  await assertFails(
    staffDb.doc('companies/comp-carelon/sync_state/supervisor_shift_reports').update({
      revision: 2,
      updatedByUid: 'phone-d-staff',
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    betaDb.doc('companies/comp-carelon/sync_state/supervisor_shift_reports').get()
  );
});


