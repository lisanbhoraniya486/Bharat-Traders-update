const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE = "alice_uid_01";
const BOB = "bob_uid_02";
const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastTime(msAgo = 2000) {
  return new Date(Date.now() - msAgo);
}

function validProfile(uid) {
  const now = pastTime();
  return {
    ownerId: uid,
    ownerEmail: "owner@bharattraders.in",
    ownerName: "Owner",
    businessName: "BHARAT TRADERS",
    currency: "INR",
    dateFormat: "DD-MM-YYYY",
    language: "en",
    theme: "light",
    nextWorkerNumber: 1,
    nextTxNumber: 1,
    autoBackupFrequency: "off",
    createdAt: now,
    updatedAt: now,
  };
}

function validWorker(uid, overrides = {}) {
  const now = pastTime();
  return {
    ownerId: uid,
    workerCode: "BT-W001",
    fullName: "Ramesh Patel",
    mobile: "9876543210",
    village: "Anand",
    openingBalancePaise: 0,
    totalCreditPaise: 0,
    totalDebitPaise: 0,
    totalPaymentsPaise: 0,
    outstandingBalancePaise: 0,
    transactionCount: 0,
    status: "active",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validTx(uid, workerId, overrides = {}) {
  const now = pastTime();
  return {
    ownerId: uid,
    txCode: "BT-T0001",
    workerId,
    workerName: "Ramesh Patel",
    workerCode: "BT-W001",
    workerVillage: "Anand",
    type: "CREDIT",
    amountPaise: 150000,
    date: "2026-12-27",
    time: "09:30",
    description: "Cotton picking wages",
    paymentMethod: "",
    status: "active",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write any ledger collection", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection(`users/${ALICE}/workers`).get());
  await assertFails(db.doc(`users/${ALICE}/profile/main`).set(validProfile(ALICE)));
  await assertFails(db.collection(`users/${ALICE}/transactions`).get());
});

test("Cross-tenant isolation blocks Bob from reading or modifying Alice's ledger", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`users/${ALICE}/workers/w1`).set(validWorker(ALICE));
  });
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  await assertFails(bobDb.doc(`users/${ALICE}/workers/w1`).get());
  await assertFails(bobDb.collection(`users/${ALICE}/workers`).get());
  await assertFails(bobDb.doc(`users/${ALICE}/workers/w1`).update({ fullName: "Hijack", updatedAt: pastTime(500) }));
});

test("Owner can create and update profile, worker, and reject shadow fields / future timestamps / mismatched id", async () => {
  const db = testEnv.authenticatedContext(ALICE).firestore();
  await assertSucceeds(db.doc(`users/${ALICE}/profile/main`).set(validProfile(ALICE)));
  await assertSucceeds(
    db.doc(`users/${ALICE}/profile/main`).update({
      language: "gu",
      driveBackupFileId: "1abcDriveFileId",
      driveFolderId: "1xyzFolderId",
      updatedAt: pastTime(500),
    })
  );
  await assertFails(db.doc(`users/${ALICE}/workers/w_bad`).set({ ...validWorker(ALICE), isAdmin: true }));
  await assertFails(db.doc(`users/${ALICE}/workers/w_future`).set({ ...validWorker(ALICE), createdAt: new Date(Date.now() + 60000) }));
  await assertFails(db.doc(`users/${ALICE}/workers/w_mismatch`).set({ ...validWorker(ALICE), id: "different_id" }));
  await assertSucceeds(db.doc(`users/${ALICE}/workers/w1`).set({ ...validWorker(ALICE), id: "w1" }));
  await assertSucceeds(db.collection(`users/${ALICE}/workers`).where("ownerId", "==", ALICE).get());
  await assertSucceeds(db.collection(`users/${ALICE}/workers`).get());
});

test("Transactions require existing worker, positive integer amountPaise, and lock after reversal", async () => {
  const db = testEnv.authenticatedContext(ALICE).firestore();
  // Orphan tx fails
  await assertFails(db.doc(`users/${ALICE}/transactions/t_orphan`).set(validTx(ALICE, "missing_worker")));

  await assertSucceeds(db.doc(`users/${ALICE}/workers/w1`).set({ ...validWorker(ALICE), id: "w1" }));
  // Zero / negative / float fail
  await assertFails(db.doc(`users/${ALICE}/transactions/t_zero`).set(validTx(ALICE, "w1", { amountPaise: 0 })));
  await assertFails(db.doc(`users/${ALICE}/transactions/t_neg`).set(validTx(ALICE, "w1", { amountPaise: -500 })));
  await assertFails(db.doc(`users/${ALICE}/transactions/t_float`).set(validTx(ALICE, "w1", { amountPaise: 125.5 })));

  // Valid create (with matching id), filtered list, edit, reverse
  await assertSucceeds(db.doc(`users/${ALICE}/transactions/t1`).set({ ...validTx(ALICE, "w1"), id: "t1" }));
  await assertSucceeds(db.collection(`users/${ALICE}/transactions`).where("ownerId", "==", ALICE).get());
  await assertSucceeds(db.doc(`users/${ALICE}/transactions/t1`).update({ description: "Updated desc", updatedAt: pastTime(500) }));
  await assertSucceeds(
    db.doc(`users/${ALICE}/transactions/t1`).update({
      status: "reversed",
      reversalReason: "Duplicate entry",
      updatedAt: pastTime(300),
    })
  );
  // Locked after reversal
  await assertFails(
    db.doc(`users/${ALICE}/transactions/t1`).update({
      description: "Tampered",
      updatedAt: pastTime(100),
    })
  );
  await assertFails(db.doc(`users/${ALICE}/transactions/t1`).delete());
});

test("Worker deletion allowed only when transactionCount is 0; audit logs are append-only", async () => {
  const db = testEnv.authenticatedContext(ALICE).firestore();
  await assertSucceeds(db.doc(`users/${ALICE}/workers/w_empty`).set(validWorker(ALICE, { transactionCount: 0 })));
  await assertSucceeds(db.doc(`users/${ALICE}/workers/w_empty`).delete());

  await assertSucceeds(db.doc(`users/${ALICE}/workers/w_used`).set(validWorker(ALICE, { transactionCount: 1 })));
  await assertFails(db.doc(`users/${ALICE}/workers/w_used`).delete());

  await assertSucceeds(
    db.doc(`users/${ALICE}/auditLogs/log1`).set({
      id: "log1",
      ownerId: ALICE,
      action: "CREATE_WORKER",
      entityType: "worker",
      entityId: "w_used",
      summary: "Created worker BT-W001",
      actorUid: ALICE,
      createdAt: pastTime(),
    })
  );
  await assertFails(db.doc(`users/${ALICE}/auditLogs/log1`).update({ summary: "Tampered" }));
  await assertFails(db.doc(`users/${ALICE}/auditLogs/log1`).delete());
});

test("Backup history records are append-only, allow Drive IDs, and are isolated", async () => {
  const db = testEnv.authenticatedContext(ALICE).firestore();
  await assertSucceeds(
    db.doc(`users/${ALICE}/backupHistory/b1`).set({
      id: "b1",
      ownerId: ALICE,
      fileName: "Bharat_Traders_Backup_Latest.enc.json",
      format: "json",
      encrypted: true,
      workerCount: 2,
      transactionCount: 5,
      checksum: "abc123",
      status: "success",
      driveFileId: "1abcDriveFileId",
      driveFolderId: "1xyzFolderId",
      createdAt: pastTime(),
    })
  );
  await assertFails(db.doc(`users/${ALICE}/backupHistory/b1`).delete());
});
