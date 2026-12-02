const test = require('node:test');
const fs = require('node:fs');
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require('@firebase/rules-unit-testing');

const PROJECT_ID = 'demo-no-project';
const DATABASE_ID = 'ai-studio-android-kvworkpl-9e587ff8-d3bd-42df-a9d4-41ee5337cbf9';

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

test('1. Unauthenticated requests are denied across all collections', async () => {
  const db = unauthDb();
  const ts = pastDate();

  await assertFails(db.doc('users/user-1').get());
  await assertFails(db.doc('company_codes/CARELONDTSS').get());
  await assertFails(db.doc('companies/comp-carelon').get());
  await assertFails(db.doc('companies/comp-carelon/members/user-1').get());
  await assertFails(db.doc('companies/comp-carelon/sync_state/supervisors').get());
  await assertFails(db.doc('companies/comp-carelon/sync_state/theme').get());
  await assertFails(db.doc('companies/comp-carelon/sync_state/geofence').get());
  await assertFails(db.doc('companies/comp-carelon/sync_state/directory').get());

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

test('2. Collection list enumeration is denied on every collection even for Super Admin', async () => {
  const superDb = authDb('super-uid', {
    email: 'vineethkv563@gmail.com',
    email_verified: true,
  });

  await assertFails(superDb.collection('users').get());
  await assertFails(superDb.collection('company_codes').get());
  await assertFails(superDb.collection('companies').get());
  await assertFails(superDb.collection('companies/comp-carelon/members').get());
  await assertFails(superDb.collection('companies/comp-carelon/sync_state').get());
});

test('3. /users/{userId} enforces strict owner isolation, schema allowlist, immutable createdAt, and timestamp bounds', async () => {
  const aliceDb = authDb('alice-uid');
  const bobDb = authDb('bob-uid');
  const created = pastDate(5000);

  // Valid create by owner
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

  // Owner can read own profile
  await assertSucceeds(aliceDb.doc('users/alice-uid').get());

  // Cross-user read & write denied
  await assertFails(bobDb.doc('users/alice-uid').get());
  await assertFails(
    bobDb.doc('users/alice-uid').update({
      displayName: 'Hacked',
      updatedAt: pastDate(1000),
    })
  );

  // Shadow field injection denied on create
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

  // Future timestamp tampering denied
  await assertFails(
    aliceDb.doc('users/alice-uid').update({
      displayName: 'Alice Future',
      updatedAt: futureDate(),
    })
  );

  // Immutable createdAt tamper denied
  await assertFails(
    aliceDb.doc('users/alice-uid').update({
      createdAt: pastDate(1000),
      updatedAt: pastDate(500),
    })
  );

  // Valid update of allowed mutable fields succeeds
  await assertSucceeds(
    aliceDb.doc('users/alice-uid').update({
      displayName: 'Alice Updated',
      updatedAt: pastDate(500),
    })
  );
});

test('4. Company workspace, company code lookup, member code-verification, and zero self-escalation', async () => {
  const ownerDb = authDb('owner-carelon');
  const phone2Db = authDb('phone2-staff');
  const spoofSuperDb = authDb('spoof-uid', {
    email: 'vineethkv563@gmail.com',
    email_verified: false, // unverified spoof MUST fail
  });
  const realSuperDb = authDb('real-super-uid', {
    email: 'vineethkv563@gmail.com',
    email_verified: true,
  });
  const ts = pastDate(5000);

  // Forged ownerUid denied on company create
  await assertFails(
    phone2Db.doc('companies/comp-carelon').set({
      companyCode: 'CARELONDTSS',
      companyName: 'Carelon',
      companyStatus: 'ACTIVE',
      ownerUid: 'owner-carelon',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Legitimate owner creates Carelon workspace & lookup code
  await assertSucceeds(
    ownerDb.doc('companies/comp-carelon').set({
      companyCode: 'CARELONDTSS',
      companyName: 'Carelon',
      companyStatus: 'ACTIVE',
      ownerUid: 'owner-carelon',
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    ownerDb.doc('company_codes/CARELONDTSS').set({
      companyId: 'comp-carelon',
      companyName: 'Carelon',
      companyStatus: 'ACTIVE',
      ownerUid: 'owner-carelon',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Phone 2 can do exact lookup on company code
  await assertSucceeds(phone2Db.doc('company_codes/CARELONDTSS').get());

  // Phone 2 CANNOT join with wrong company code
  await assertFails(
    phone2Db.doc('companies/comp-carelon/members/phone2-staff').set({
      userId: 'phone2-staff',
      companyId: 'comp-carelon',
      companyCode: 'WRONGCODE',
      syncRole: 'MEMBER',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Phone 2 CANNOT self-assign syncRole = ADMIN on create
  await assertFails(
    phone2Db.doc('companies/comp-carelon/members/phone2-staff').set({
      userId: 'phone2-staff',
      companyId: 'comp-carelon',
      companyCode: 'CARELONDTSS',
      syncRole: 'ADMIN',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Phone 2 joins cleanly as MEMBER with valid Carelon code
  await assertSucceeds(
    phone2Db.doc('companies/comp-carelon/members/phone2-staff').set({
      userId: 'phone2-staff',
      companyId: 'comp-carelon',
      companyCode: 'CARELONDTSS',
      syncRole: 'MEMBER',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Phone 2 CANNOT self-promote from MEMBER -> ADMIN
  await assertFails(
    phone2Db.doc('companies/comp-carelon/members/phone2-staff').update({
      syncRole: 'ADMIN',
      updatedAt: pastDate(1000),
    })
  );

  // Unverified email spoof CANNOT act as Super Admin
  await assertFails(spoofSuperDb.doc('companies/comp-carelon').get());
  await assertFails(
    spoofSuperDb.doc('companies/comp-carelon/members/phone2-staff').update({
      syncRole: 'ADMIN',
      updatedAt: pastDate(1000),
    })
  );

  // Verified bootstrapped Super Admin CAN inspect and promote member
  await assertSucceeds(realSuperDb.doc('companies/comp-carelon').get());
  await assertSucceeds(
    realSuperDb.doc('companies/comp-carelon/members/phone2-staff').update({
      syncRole: 'ADMIN',
      updatedAt: pastDate(1000),
    })
  );
});

test('5. Live sync_state (supervisors, theme, geofence, directory): cross-phone read allowed for same company, cross-company strictly isolated', async () => {
  const carelonOwnerDb = authDb('owner-carelon');
  const carelonPhone2Db = authDb('member-carelon');
  const companyBOwnerDb = authDb('owner-beta');
  const companyBPhone2Db = authDb('member-beta');
  const ts = pastDate(5000);

  // Seed Carelon & Company B workspaces via security-rule-bypassing helper
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore(DATABASE_ID);
    await adminDb.doc('companies/comp-carelon').set({
      companyCode: 'CARELONDTSS',
      companyName: 'Carelon',
      companyStatus: 'ACTIVE',
      ownerUid: 'owner-carelon',
      createdAt: ts,
      updatedAt: ts,
    });
    await adminDb.doc('companies/comp-carelon/members/member-carelon').set({
      userId: 'member-carelon',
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
      ownerUid: 'owner-beta',
      createdAt: ts,
      updatedAt: ts,
    });
    await adminDb.doc('companies/comp-beta/members/member-beta').set({
      userId: 'member-beta',
      companyId: 'comp-beta',
      companyCode: 'BETACORP2026',
      syncRole: 'MEMBER',
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // Carelon Admin publishes Supervisors & Shift Mobiles
  await assertSucceeds(
    carelonOwnerDb.doc('companies/comp-carelon/sync_state/supervisors').set({
      companyId: 'comp-carelon',
      records: [
        {
          id: 'sup-1',
          companyId: 'comp-carelon',
          fullName: 'Rajesh Kumar',
          phoneNumber: '+919876543210',
          contactType: 'SUPERVISOR',
          shiftName: 'Morning Shift',
        },
        {
          id: 'sm-1',
          companyId: 'comp-carelon',
          fullName: '1st Shift Mobile Desk',
          phoneNumber: '+919876500001',
          contactType: 'SHIFT_MOBILE',
          priorityOrder: 1,
        },
      ],
      revision: 1,
      updatedByCode: 'admin',
      updatedByUid: 'owner-carelon',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Carelon Admin publishes Festival Theme, Geofence, and Directory
  await assertSucceeds(
    carelonOwnerDb.doc('companies/comp-carelon/sync_state/theme').set({
      companyId: 'comp-carelon',
      companyName: 'Carelon',
      activeMode: 'FESTIVAL',
      supervisorDutyPhotoAccess: true,
      festivalEventTitle: 'Diwali Celebration',
      festivalThemeKey: 'FESTIVAL_GOLD',
      updatedByCode: 'admin',
      updatedByName: 'Super Admin',
      updatedByUid: 'owner-carelon',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    carelonOwnerDb.doc('companies/comp-carelon/sync_state/geofence').set({
      companyId: 'comp-carelon',
      siteId: 'site-carelon',
      name: 'Carelon Campus',
      address: 'Tech Park Tower A',
      latitude: 12.9716,
      longitude: 77.5946,
      radiusMeters: 250,
      active: true,
      maxAccuracyMeters: 85,
      blockMockLocations: true,
      enforceOnShiftLogin: true,
      updatedByCode: 'admin',
      updatedByUid: 'owner-carelon',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    carelonOwnerDb.doc('companies/comp-carelon/sync_state/directory').set({
      companyId: 'comp-carelon',
      records: [{ id: 'emp-1', employeeCode: 'EMP001', fullName: 'Asha' }],
      revision: 1,
      updatedByCode: 'admin',
      updatedByUid: 'owner-carelon',
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Carelon Phone 2 (MEMBER) CAN read all 4 Carelon sync_state docs in real time
  await assertSucceeds(carelonPhone2Db.doc('companies/comp-carelon/sync_state/supervisors').get());
  await assertSucceeds(carelonPhone2Db.doc('companies/comp-carelon/sync_state/theme').get());
  await assertSucceeds(carelonPhone2Db.doc('companies/comp-carelon/sync_state/geofence').get());
  await assertSucceeds(carelonPhone2Db.doc('companies/comp-carelon/sync_state/directory').get());

  // Carelon Phone 2 (MEMBER) CANNOT overwrite supervisors or theme
  await assertFails(
    carelonPhone2Db.doc('companies/comp-carelon/sync_state/supervisors').update({
      records: [],
      revision: 2,
      updatedByCode: 'staff',
      updatedByUid: 'member-carelon',
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    carelonPhone2Db.doc('companies/comp-carelon/sync_state/theme').update({
      activeMode: 'DUTY',
      updatedByUid: 'member-carelon',
      updatedAt: pastDate(500),
    })
  );

  // STRICT MULTI-COMPANY ISOLATION: Company B Owner & Member CANNOT read OR write Carelon data!
  await assertFails(companyBOwnerDb.doc('companies/comp-carelon/sync_state/supervisors').get());
  await assertFails(companyBOwnerDb.doc('companies/comp-carelon/sync_state/theme').get());
  await assertFails(companyBPhone2Db.doc('companies/comp-carelon/sync_state/supervisors').get());
  await assertFails(companyBPhone2Db.doc('companies/comp-carelon/sync_state/theme').get());
  await assertFails(companyBPhone2Db.doc('companies/comp-carelon/sync_state/geofence').get());
  await assertFails(companyBPhone2Db.doc('companies/comp-carelon/sync_state/directory').get());

  // Anti-tampering on update: shadow field, createdAt mutation, and future timestamp denied
  await assertFails(
    carelonOwnerDb.doc('companies/comp-carelon/sync_state/supervisors').update({
      records: [],
      revision: 2,
      updatedByCode: 'admin',
      updatedByUid: 'owner-carelon',
      updatedAt: pastDate(500),
      injectedField: 'evil',
    })
  );
  await assertFails(
    carelonOwnerDb.doc('companies/comp-carelon/sync_state/supervisors').update({
      records: [],
      revision: 2,
      updatedByCode: 'admin',
      updatedByUid: 'owner-carelon',
      createdAt: pastDate(200),
      updatedAt: pastDate(100),
    })
  );
  await assertFails(
    carelonOwnerDb.doc('companies/comp-carelon/sync_state/supervisors').update({
      records: [],
      revision: 2,
      updatedByCode: 'admin',
      updatedByUid: 'owner-carelon',
      updatedAt: futureDate(),
    })
  );

  // Valid update by Carelon Admin succeeds
  await assertSucceeds(
    carelonOwnerDb.doc('companies/comp-carelon/sync_state/supervisors').update({
      records: [],
      revision: 2,
      updatedByCode: 'admin',
      updatedByUid: 'owner-carelon',
      updatedAt: pastDate(500),
    })
  );
});
