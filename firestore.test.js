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
    ownerId: uid, ownerEmail: "owner@bharattraders.in", ownerName: "Owner",
    businessName: "BHARAT TRADERS", currency: "INR", dateFormat: "DD-MM-YYYY",
    language: "en", theme: "light", nextWorkerNumber: 1, nextTxNumber: 1,
    autoBackupFrequency: "off", createdAt: now, updatedAt: now,
  };
}

function validWorker(uid, overrides = {}) {
  const now = pastTime();
  return {
    ownerId: uid, workerCode: "BT-W001", fullName: "Ramesh Patel",
    mobile: "9876543210", village: "Anand", openingBalancePaise: 0,
    totalCreditPaise: 0, totalDebitPaise: 0, totalPaymentsPaise: 0,
    outstandingBalancePaise: 0, transactionCount: 0, status: "active",
    createdAt: now, updatedAt: now, ...overrides,
  };
}

function validTx(uid, workerId, overrides = {}) {
  const now = pastTime();
  return {
    ownerId: uid, txCode: "BT-T0001", workerId, workerName: "Ramesh Patel",
    workerCode: "BT-W001", workerVillage: "Anand", type: "CREDIT",
    amountPaise: 150000, date: "2026-12-27", time: "09:30",
    description: "Cotton picking wages", paymentMethod: "", status: "active",
    createdAt: now, updatedAt: now, ...overrides,
  };
}

function validFarmer(uid, id, overrides = {}) {
  const now = pastTime();
  return {
    id, ownerId: uid, farmerCode: "FRM-001", fullName: "Kishore Desai",
    village: "Morbi", mobile: "9876500001", totalArrivedGrams: 0,
    totalSoldGrams: 0, totalGrossSalePaise: 0, totalCommissionPaise: 0,
    totalDeductionsPaise: 0, totalPayablePaise: 0, totalPaidPaise: 0,
    outstandingPayablePaise: 0, arrivalCount: 0, saleCount: 0, paymentCount: 0,
    status: "active", createdAt: now, updatedAt: now, ...overrides,
  };
}

function validBuyer(uid, id, overrides = {}) {
  const now = pastTime();
  return {
    id, ownerId: uid, buyerCode: "BUY-001", businessName: "Patel Agro Mills",
    ownerName: "Mahesh Patel", mobile: "9876500002", village: "Rajkot",
    totalPurchasedGrams: 0, totalPurchasePaise: 0, totalReceivedPaise: 0,
    outstandingReceivablePaise: 0, purchaseCount: 0, paymentCount: 0,
    status: "active", createdAt: now, updatedAt: now, ...overrides,
  };
}

function validCommodity(uid, id) {
  const now = pastTime();
  return {
    id, ownerId: uid, code: "COTTON", name: "Cotton", defaultUnit: "quintal",
    commissionType: "percent", commissionRateBps: 250, commissionFixedPaise: 0,
    effectiveFrom: "2026-12-01",
    commissionHistory: [{ effectiveFrom: "2026-12-01", commissionType: "percent", rateBps: 250, fixedPaise: 0, note: "Initial" }],
    status: "active", createdAt: now, updatedAt: now,
  };
}

function validAccount(uid, id) {
  const now = pastTime();
  return {
    id, ownerId: uid, accountCode: "CASH-1", name: "Main Cash", accountType: "cash",
    openingBalancePaise: 500000, currentBalancePaise: 500000,
    status: "active", createdAt: now, updatedAt: now,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: { rules, host: emulatorHost, port: emulatorPort },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write Worker, APMC, or AI chat collections", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection(`users/${ALICE}/workers`).get());
  await assertFails(db.doc(`users/${ALICE}/profile/main`).set(validProfile(ALICE)));
  await assertFails(db.collection(`users/${ALICE}/transactions`).get());
  await assertFails(db.collection(`users/${ALICE}/farmers`).where("ownerId", "==", ALICE).get());
  await assertFails(db.collection(`users/${ALICE}/aiConversations`).where("ownerId", "==", ALICE).get());
});

test("Cross-tenant isolation blocks Bob from reading or modifying Alice's ledger or APMC data", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`users/${ALICE}/workers/w1`).set(validWorker(ALICE));
    await ctx.firestore().doc(`users/${ALICE}/farmers/f1`).set(validFarmer(ALICE, "f1"));
    await ctx.firestore().doc(`users/${ALICE}/aiConversations/c1`).set({
      id: "c1", ownerId: ALICE, title: "Private", lastMessagePreview: "hi",
      messageCount: 1, lastActiveAtMs: 1000, status: "active",
      createdAt: pastTime(), updatedAt: pastTime(),
    });
  });
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  await assertFails(bobDb.doc(`users/${ALICE}/workers/w1`).get());
  await assertFails(bobDb.collection(`users/${ALICE}/workers`).get());
  await assertFails(bobDb.doc(`users/${ALICE}/farmers/f1`).get());
  await assertFails(bobDb.collection(`users/${ALICE}/farmers`).where("ownerId", "==", ALICE).get());
  await assertFails(bobDb.doc(`users/${ALICE}/aiConversations/c1`).get());
});

test("Owner can create/update profile, worker, and reject shadow fields / future timestamps / mismatched id", async () => {
  const db = testEnv.authenticatedContext(ALICE).firestore();
  await assertSucceeds(db.doc(`users/${ALICE}/profile/main`).set(validProfile(ALICE)));
  await assertSucceeds(db.doc(`users/${ALICE}/profile/main`).update({
    language: "gu", driveBackupFileId: "1abcDriveFileId", driveFolderId: "1xyzFolderId", updatedAt: pastTime(500),
  }));
  await assertFails(db.doc(`users/${ALICE}/workers/w_bad`).set({ ...validWorker(ALICE), isAdmin: true }));
  await assertFails(db.doc(`users/${ALICE}/workers/w_future`).set({ ...validWorker(ALICE), createdAt: new Date(Date.now() + 60000) }));
  await assertFails(db.doc(`users/${ALICE}/workers/w_mismatch`).set({ ...validWorker(ALICE), id: "different_id" }));
  await assertSucceeds(db.doc(`users/${ALICE}/workers/w1`).set({ ...validWorker(ALICE), id: "w1" }));
  await assertSucceeds(db.collection(`users/${ALICE}/workers`).where("ownerId", "==", ALICE).get());
});

test("Transactions require existing worker, positive integer amountPaise, and lock after reversal", async () => {
  const db = testEnv.authenticatedContext(ALICE).firestore();
  await assertFails(db.doc(`users/${ALICE}/transactions/t_orphan`).set(validTx(ALICE, "missing_worker")));
  await assertSucceeds(db.doc(`users/${ALICE}/workers/w1`).set({ ...validWorker(ALICE), id: "w1" }));
  await assertFails(db.doc(`users/${ALICE}/transactions/t_zero`).set(validTx(ALICE, "w1", { amountPaise: 0 })));
  await assertFails(db.doc(`users/${ALICE}/transactions/t_neg`).set(validTx(ALICE, "w1", { amountPaise: -500 })));
  await assertFails(db.doc(`users/${ALICE}/transactions/t_float`).set(validTx(ALICE, "w1", { amountPaise: 125.5 })));
  await assertSucceeds(db.doc(`users/${ALICE}/transactions/t1`).set({ ...validTx(ALICE, "w1"), id: "t1" }));
  await assertSucceeds(db.doc(`users/${ALICE}/transactions/t1`).update({ status: "reversed", reversalReason: "Dup", updatedAt: pastTime(300) }));
  await assertFails(db.doc(`users/${ALICE}/transactions/t1`).update({ description: "Tampered", updatedAt: pastTime(100) }));
  await assertFails(db.doc(`users/${ALICE}/transactions/t1`).delete());
});

test("APMC collections enforce ownerId-filtered list, balance equations, reversed allocation invariant, and append-only journals", async () => {
  const db = testEnv.authenticatedContext(ALICE).firestore();
  const now = pastTime();

  // Create master entities
  await assertSucceeds(db.doc(`users/${ALICE}/farmers/f1`).set(validFarmer(ALICE, "f1")));
  await assertFails(db.doc(`users/${ALICE}/farmers/f_bad`).set(validFarmer(ALICE, "f_bad", { totalPayablePaise: 1000, outstandingPayablePaise: 500 })));
  await assertSucceeds(db.doc(`users/${ALICE}/buyers/b1`).set(validBuyer(ALICE, "b1")));
  await assertSucceeds(db.doc(`users/${ALICE}/commodities/c1`).set(validCommodity(ALICE, "c1")));
  await assertSucceeds(db.doc(`users/${ALICE}/cash_bank_accounts/acc1`).set(validAccount(ALICE, "acc1")));

  // ownerId-filtered list allowed; unfiltered denied
  await assertSucceeds(db.collection(`users/${ALICE}/farmers`).where("ownerId", "==", ALICE).get());
  await assertFails(db.collection(`users/${ALICE}/farmers`).get());

  // Arrival lot math enforced
  await assertSucceeds(db.doc(`users/${ALICE}/arrivals/arr1`).set({
    id: "arr1", ownerId: ALICE, arrivalCode: "ARR-001", farmerId: "f1", farmerCode: "FRM-001",
    farmerName: "Kishore Desai", commodityId: "c1", commodityName: "Cotton", date: "2026-12-27",
    unit: "quintal", bagCount: 10, grossWeightGrams: 500000, deductionGrams: 10000,
    netWeightGrams: 490000, soldWeightGrams: 0, reservedWeightGrams: 0, remainingWeightGrams: 490000,
    status: "open", createdAt: now, updatedAt: now,
  }));
  await assertFails(db.doc(`users/${ALICE}/arrivals/arr_bad`).set({
    id: "arr_bad", ownerId: ALICE, arrivalCode: "ARR-002", farmerId: "f1", farmerCode: "FRM-001",
    farmerName: "Kishore Desai", commodityId: "c1", commodityName: "Cotton", date: "2026-12-27",
    unit: "quintal", bagCount: 10, grossWeightGrams: 500000, deductionGrams: 10000,
    netWeightGrams: 499999, soldWeightGrams: 0, reservedWeightGrams: 0, remainingWeightGrams: 499999,
    status: "open", createdAt: now, updatedAt: now,
  }));

  // Sale + SaleAllocation reversal invariant (outstandingPaise == 0 when reversed!)
  await assertSucceeds(db.doc(`users/${ALICE}/sales/sal1`).set({
    id: "sal1", ownerId: ALICE, saleCode: "SAL-001", arrivalId: "arr1", arrivalCode: "ARR-001",
    farmerId: "f1", farmerCode: "FRM-001", farmerName: "Kishore Desai", commodityId: "c1",
    commodityName: "Cotton", date: "2026-12-27", unit: "quintal", totalWeightGrams: 100000,
    grossSalePaise: 500000, commissionType: "percent", commissionRateBps: 250,
    commissionFixedPaise: 0, commissionPaise: 12500, commissionOverridden: false,
    otherDeductionsPaise: 0, netFarmerPayablePaise: 487500, allocationCount: 1,
    status: "active", createdAt: now, updatedAt: now,
  }));
  await assertSucceeds(db.doc(`users/${ALICE}/sale_allocations/alc1`).set({
    id: "alc1", ownerId: ALICE, saleId: "sal1", saleCode: "SAL-001", arrivalId: "arr1",
    farmerId: "f1", farmerName: "Kishore Desai", buyerId: "b1", buyerCode: "BUY-001",
    buyerBusinessName: "Patel Agro Mills", commodityId: "c1", commodityName: "Cotton",
    date: "2026-12-27", dueDate: "2027-01-03", unit: "quintal", quantityGrams: 100000,
    ratePaisePerUnit: 500000, grossAmountPaise: 500000, collectedPaise: 0,
    outstandingPaise: 500000, status: "open", createdAt: now, updatedAt: now,
  }));
  await assertSucceeds(db.doc(`users/${ALICE}/sale_allocations/alc1`).update({
    status: "reversed", outstandingPaise: 0, updatedAt: pastTime(400),
  }));

  // Double-entry journal: balanced passes, unbalanced fails, updates/deletes denied
  await assertFails(db.doc(`users/${ALICE}/accounting_entries/j_bad`).set({
    id: "j_bad", ownerId: ALICE, entryCode: "JRN-001", date: "2026-12-27", refType: "sale",
    refId: "sal1", description: "Bad", totalDebitPaise: 500000, totalCreditPaise: 400000,
    lines: [
      { accountCode: "BUYER_RECEIVABLE", debitPaise: 500000, creditPaise: 0 },
      { accountCode: "FARMER_PAYABLE", debitPaise: 0, creditPaise: 400000 },
    ],
    isReversal: false, reversesEntryId: "", status: "posted", createdAt: now,
  }));
  await assertSucceeds(db.doc(`users/${ALICE}/accounting_entries/j1`).set({
    id: "j1", ownerId: ALICE, entryCode: "JRN-001", date: "2026-12-27", refType: "sale",
    refId: "sal1", description: "Balanced sale", totalDebitPaise: 500000, totalCreditPaise: 500000,
    lines: [
      { accountCode: "BUYER_RECEIVABLE", debitPaise: 500000, creditPaise: 0 },
      { accountCode: "COMMISSION_INCOME", debitPaise: 0, creditPaise: 12500 },
      { accountCode: "FARMER_PAYABLE", debitPaise: 0, creditPaise: 487500 },
    ],
    isReversal: false, reversesEntryId: "", status: "posted", createdAt: now,
  }));
  await assertFails(db.doc(`users/${ALICE}/accounting_entries/j1`).update({ description: "Tampered" }));
  await assertFails(db.doc(`users/${ALICE}/accounting_entries/j1`).delete());

  // APMC audit log entityType accepted & immutable
  await assertSucceeds(db.doc(`users/${ALICE}/auditLogs/aud_apmc`).set({
    id: "aud_apmc", ownerId: ALICE, action: "sale_created", entityType: "sale",
    entityId: "sal1", summary: "Created APMC sale SAL-001", actorUid: ALICE, createdAt: now,
  }));
  await assertFails(db.doc(`users/${ALICE}/auditLogs/aud_apmc`).delete());
});

test("Persistent AI conversations and messages enforce immutable content/role/createdAtMs", async () => {
  const db = testEnv.authenticatedContext(ALICE).firestore();
  const now = pastTime();
  await assertSucceeds(db.doc(`users/${ALICE}/aiConversations/conv1`).set({
    id: "conv1", ownerId: ALICE, title: "Cotton Sale", lastMessagePreview: "Record arrival",
    messageCount: 1, lastActiveAtMs: 1735000000000, status: "active", createdAt: now, updatedAt: now,
  }));
  await assertSucceeds(db.doc(`users/${ALICE}/aiConversations/conv1/messages/m1`).set({
    id: "m1", ownerId: ALICE, conversationId: "conv1", role: "assistant",
    content: "Please confirm arrival creation.", timestampLabel: "10:15",
    createdAtMs: 1735000000000, msgStatus: "normal", syncStatus: "synced",
    metaJson: "{}", createdAt: now, updatedAt: now,
  }));
  // Updating metaJson/syncStatus allowed
  await assertSucceeds(db.doc(`users/${ALICE}/aiConversations/conv1/messages/m1`).update({
    metaJson: '{"universalOps":[]}', syncStatus: "synced", updatedAt: pastTime(400),
  }));
  // Mutating historical content or role blocked
  await assertFails(db.doc(`users/${ALICE}/aiConversations/conv1/messages/m1`).update({
    content: "Rewritten history", updatedAt: pastTime(200),
  }));
  await assertFails(db.doc(`users/${ALICE}/aiConversations/conv1/messages/m1`).delete());
});

test("Worker deletion allowed only when transactionCount is 0; backup history append-only", async () => {
  const db = testEnv.authenticatedContext(ALICE).firestore();
  await assertSucceeds(db.doc(`users/${ALICE}/workers/w_empty`).set(validWorker(ALICE, { transactionCount: 0 })));
  await assertSucceeds(db.doc(`users/${ALICE}/workers/w_empty`).delete());
  await assertSucceeds(db.doc(`users/${ALICE}/workers/w_used`).set(validWorker(ALICE, { transactionCount: 1 })));
  await assertFails(db.doc(`users/${ALICE}/workers/w_used`).delete());
  await assertSucceeds(db.doc(`users/${ALICE}/backupHistory/b1`).set({
    id: "b1", ownerId: ALICE, fileName: "Bharat_Traders_Backup_Latest.enc.json",
    format: "json", encrypted: true, workerCount: 2, transactionCount: 5,
    checksum: "abc123", status: "success", driveFileId: "1abc", driveFolderId: "1xyz",
    createdAt: pastTime(),
  }));
  await assertFails(db.doc(`users/${ALICE}/backupHistory/b1`).delete());
});

test("ApmcRepository.recordArrival exact 4-op transaction (arrivals + arrival_weights + farmer update + auditLog) succeeds", async () => {
  const db = testEnv.authenticatedContext(ALICE, { email: "owner@bharattraders.in" }).firestore();
  const farmerId = "frm_mahesh01";
  const commId = "cmd_groundnut01";
  const arrId = "arr_test001";
  const wgtId = "wgt_test001";
  const audId = "aud_test001";

  // Seed farmer & commodity matching ApmcRepository.saveFarmer / saveCommodity exact keys
  await assertSucceeds(db.doc(`users/${ALICE}/farmers/${farmerId}`).set({
    id: farmerId,
    ownerId: ALICE,
    farmerCode: "FRM-TEST01",
    fullName: "TEST Farmer Mahesh",
    fatherName: "",
    village: "TEST Village",
    mobile: "9000000002",
    address: "",
    bankName: "",
    bankAccountNumber: "",
    bankIfsc: "",
    notes: "",
    totalArrivedGrams: 0,
    totalSoldGrams: 0,
    totalGrossSalePaise: 0,
    totalCommissionPaise: 0,
    totalDeductionsPaise: 0,
    totalPayablePaise: 0,
    totalPaidPaise: 0,
    outstandingPayablePaise: 0,
    arrivalCount: 0,
    saleCount: 0,
    paymentCount: 0,
    status: "active",
    createdAt: pastTime(5000),
    updatedAt: pastTime(5000),
  }));

  await assertSucceeds(db.doc(`users/${ALICE}/commodities/${commId}`).set({
    id: commId,
    ownerId: ALICE,
    code: "CMD-GRD",
    name: "TEST Groundnut",
    defaultUnit: "kg",
    commissionType: "percent",
    commissionRateBps: 200,
    commissionFixedPaise: 0,
    effectiveFrom: "2026-12-30",
    commissionHistory: [{
      effectiveFrom: "2026-12-30",
      commissionType: "percent",
      rateBps: 200,
      fixedPaise: 0,
      note: "",
    }],
    status: "active",
    createdAt: pastTime(5000),
    updatedAt: pastTime(5000),
  }));

  // Mirror exact ApmcRepository.recordArrival transaction
  await assertSucceeds(db.runTransaction(async (tx) => {
    const fRef = db.doc(`users/${ALICE}/farmers/${farmerId}`);
    const cRef = db.doc(`users/${ALICE}/commodities/${commId}`);
    const aRef = db.doc(`users/${ALICE}/arrivals/${arrId}`);
    const wRef = db.doc(`users/${ALICE}/arrival_weights/${wgtId}`);
    const audRef = db.doc(`users/${ALICE}/auditLogs/${audId}`);

    const fSnap = await tx.get(fRef);
    const cSnap = await tx.get(cRef);
    if (!fSnap.exists || !cSnap.exists) throw new Error("Missing farmer or commodity");
    const f = fSnap.data();
    const c = cSnap.data();
    const now = pastTime(500);

    tx.set(aRef, {
      id: arrId,
      ownerId: ALICE,
      arrivalCode: "ARR-TEST01",
      farmerId,
      farmerCode: f.farmerCode,
      farmerName: f.fullName,
      farmerVillage: f.village,
      commodityId: commId,
      commodityName: c.name,
      variety: "",
      date: "2026-12-30",
      unit: "kg",
      bagCount: 20,
      grossWeightGrams: 1000000,
      deductionGrams: 0,
      netWeightGrams: 1000000,
      soldWeightGrams: 0,
      reservedWeightGrams: 0,
      remainingWeightGrams: 1000000,
      qualityGrade: "",
      vehicleNumber: "",
      weighmentNote: "",
      notes: "",
      status: "open",
      createdAt: now,
      updatedAt: now,
    });

    tx.set(wRef, {
      id: wgtId,
      ownerId: ALICE,
      arrivalId: arrId,
      date: "2026-12-30",
      bagCount: 20,
      grossWeightGrams: 1000000,
      deductionGrams: 0,
      netWeightGrams: 1000000,
      slipNumber: "SLIP-1",
      notes: "",
      createdAt: now,
    });

    tx.update(fRef, {
      totalArrivedGrams: f.totalArrivedGrams + 1000000,
      arrivalCount: f.arrivalCount + 1,
      lastActivityDate: "2026-12-30",
      updatedAt: now,
    });

    tx.set(audRef, {
      id: audId,
      ownerId: ALICE,
      action: "arrival_created",
      entityType: "arrival",
      entityId: arrId,
      summary: "Arrival ARR-TEST01: 1000 kg TEST Groundnut from TEST Farmer Mahesh",
      actorUid: ALICE,
      actorEmail: "owner@bharattraders.in",
      createdAt: now,
    });
  }));

  await assertSucceeds(db.collection(`users/${ALICE}/arrivals`).where("ownerId", "==", ALICE).get());
  await assertSucceeds(db.collection(`users/${ALICE}/arrival_weights`).where("ownerId", "==", ALICE).get());
});

