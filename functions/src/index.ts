/**
 * Bharat Traders Hisab — Trusted Financial Backend (Cloud Functions v2)
 *
 * Shared identically by Web (iPhone/Desktop), Native Android, and future Native iOS.
 * Targets the EXISTING named Firestore database:
 *   ai-studio-c14fa11b-4575-431e-9757-be0110eab099
 *
 * Enforces:
 *   - Authenticated owner (request.auth.uid) + email_verified == true
 *   - Firebase App Check (enforceAppCheck: true)
 *   - Server-side validation & exact integer-paise arithmetic
 *   - Idempotency keys (/users/{uid}/idempotencyKeys/{clientRequestId})
 *   - Optimistic concurrency conflict checks (expectedUpdatedAtMs)
 *   - Atomic Firestore transactions updating tx + worker rollups + auditLog together
 *
 * Deployment (requires Firebase Blaze plan):
 *   cd functions && npm install && npm run build && npm run deploy
 */

import { onCall, HttpsError, type CallableRequest } from "firebase-functions/v2/https";
import { initializeApp } from "firebase-admin/app";
import { getFirestore, FieldValue, Timestamp } from "firebase-admin/firestore";

initializeApp();

const DATABASE_ID = "ai-studio-c14fa11b-4575-431e-9757-be0110eab099";
const db = getFirestore(DATABASE_ID);

const REGION = "asia-south1";
const TX_TYPES = new Set(["CREDIT", "DEBIT", "PAYMENT"]);
const PAYMENT_METHODS = new Set(["", "Cash", "UPI", "Bank Transfer", "Other"]);
const DATE_RE = /^\d{4}-\d{2}-\d{2}$/;

function requireOwner(req: CallableRequest<unknown>): { uid: string; email: string } {
  if (!req.auth) {
    throw new HttpsError("unauthenticated", "Google Sign-In is required.");
  }
  if (req.auth.token.email_verified !== true) {
    throw new HttpsError("permission-denied", "Verified Google email is required.");
  }
  return { uid: req.auth.uid, email: String(req.auth.token.email || "") };
}

function clip(val: unknown, max: number): string {
  return String(val ?? "").trim().slice(0, max);
}

function assertPositivePaise(val: unknown): number {
  const n = Number(val);
  if (!Number.isInteger(n) || n <= 0 || n > 100_000_000_000) {
    throw new HttpsError("invalid-argument", "amountPaise must be a positive integer paise value.");
  }
  return n;
}

function safeId(prefix: string): string {
  return `${prefix}_${db.collection("_ids").doc().id}`;
}

function istTodayISO(): string {
  return new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(new Date());
}

function computeBalance(opening: number, credit: number, debit: number, payments: number): number {
  return opening + credit - debit - payments;
}

export const createTransaction = onCall(
  { region: REGION, enforceAppCheck: true },
  async (request) => {
    const { uid, email } = requireOwner(request);
    const body = (request.data || {}) as Record<string, unknown>;

    const workerId = clip(body.workerId, 128);
    const type = clip(body.type, 16).toUpperCase();
    const amountPaise = assertPositivePaise(body.amountPaise);
    const date = clip(body.date, 10) || istTodayISO();
    const time = clip(body.time, 8);
    const description = clip(body.description, 240);
    const workDetails = clip(body.workDetails, 300);
    const paymentMethod = clip(body.paymentMethod, 32);
    const referenceNumber = clip(body.referenceNumber, 80);
    const notes = clip(body.notes, 500);
    const clientRequestId = clip(body.clientRequestId, 100);

    if (!workerId) throw new HttpsError("invalid-argument", "workerId is required.");
    if (!TX_TYPES.has(type)) throw new HttpsError("invalid-argument", "Invalid transaction type.");
    if (!DATE_RE.test(date)) throw new HttpsError("invalid-argument", "date must be YYYY-MM-DD.");
    if (!description) throw new HttpsError("invalid-argument", "description is required.");
    if (!PAYMENT_METHODS.has(paymentMethod)) throw new HttpsError("invalid-argument", "Invalid paymentMethod.");

    const userRoot = db.collection("users").doc(uid);
    const profileRef = userRoot.collection("profile").doc("main");
    const workerRef = userRoot.collection("workers").doc(workerId);
    const idemRef = clientRequestId ? userRoot.collection("idempotencyKeys").doc(clientRequestId) : null;

    return db.runTransaction(async (tx) => {
      if (idemRef) {
        const idemSnap = await tx.get(idemRef);
        if (idemSnap.exists) {
          const prev = idemSnap.data()!;
          return {
            duplicate: true,
            txId: prev.txId,
            txCode: prev.txCode,
            outstandingBalancePaise: prev.outstandingBalancePaise,
          };
        }
      }

      const [profSnap, workerSnap] = await Promise.all([tx.get(profileRef), tx.get(workerRef)]);
      if (!workerSnap.exists) throw new HttpsError("not-found", "Worker does not exist.");

      const w = workerSnap.data()!;
      const nextNum = Math.max(1, Number(profSnap.data()?.nextTxNumber || 1));
      const txCode = `BT-T${String(nextNum).padStart(4, "0")}`;
      const txId = safeId("tx");
      const txRef = userRoot.collection("transactions").doc(txId);

      const newCredit = Number(w.totalCreditPaise || 0) + (type === "CREDIT" ? amountPaise : 0);
      const newDebit = Number(w.totalDebitPaise || 0) + (type === "DEBIT" ? amountPaise : 0);
      const newPayments = Number(w.totalPaymentsPaise || 0) + (type === "PAYMENT" ? amountPaise : 0);
      const outstanding = computeBalance(Number(w.openingBalancePaise || 0), newCredit, newDebit, newPayments);
      const lastDate = !w.lastTransactionDate || date > w.lastTransactionDate ? date : w.lastTransactionDate;

      tx.set(txRef, {
        id: txId,
        ownerId: uid,
        txCode,
        workerId,
        workerName: clip(w.fullName, 120),
        workerCode: clip(w.workerCode, 24),
        workerVillage: clip(w.village, 100),
        type,
        amountPaise,
        date,
        time,
        description,
        workDetails,
        paymentMethod,
        referenceNumber,
        notes,
        status: "active",
        reversalReason: "",
        clientRequestId,
        createdBy: email,
        updatedBy: email,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });

      tx.update(workerRef, {
        totalCreditPaise: newCredit,
        totalDebitPaise: newDebit,
        totalPaymentsPaise: newPayments,
        outstandingBalancePaise: outstanding,
        transactionCount: Number(w.transactionCount || 0) + 1,
        lastTransactionDate: lastDate,
        updatedAt: FieldValue.serverTimestamp(),
      });

      tx.update(profileRef, {
        nextTxNumber: nextNum + 1,
        updatedAt: FieldValue.serverTimestamp(),
      });

      const logId = safeId("log");
      tx.set(userRoot.collection("auditLogs").doc(logId), {
        id: logId,
        ownerId: uid,
        action: `CREATE_TX_${type}`,
        entityType: "transaction",
        entityId: txId,
        summary: `Posted ${txCode} (${type}) Rs.${(amountPaise / 100).toFixed(2)} for ${w.fullName}`,
        actorUid: uid,
        actorEmail: email,
        createdAt: FieldValue.serverTimestamp(),
      });

      if (idemRef) {
        tx.set(idemRef, { txId, txCode, outstandingBalancePaise: outstanding, createdAt: FieldValue.serverTimestamp() });
      }

      return { duplicate: false, txId, txCode, outstandingBalancePaise: outstanding };
    });
  }
);

export const editTransaction = onCall(
  { region: REGION, enforceAppCheck: true },
  async (request) => {
    const { uid, email } = requireOwner(request);
    const body = (request.data || {}) as Record<string, unknown>;

    const txId = clip(body.txId, 128);
    const type = clip(body.type, 16).toUpperCase();
    const amountPaise = assertPositivePaise(body.amountPaise);
    const date = clip(body.date, 10);
    const description = clip(body.description, 240);
    const expectedUpdatedAtMs = Number(body.expectedUpdatedAtMs || 0);

    if (!txId || !TX_TYPES.has(type) || !DATE_RE.test(date) || !description) {
      throw new HttpsError("invalid-argument", "Invalid edit payload.");
    }

    const userRoot = db.collection("users").doc(uid);
    const txRef = userRoot.collection("transactions").doc(txId);

    return db.runTransaction(async (tx) => {
      const txSnap = await tx.get(txRef);
      if (!txSnap.exists) throw new HttpsError("not-found", "Transaction not found.");
      const existing = txSnap.data()!;
      if (existing.status === "reversed") {
        throw new HttpsError("failed-precondition", "Reversed transactions are locked and cannot be edited.");
      }

      const serverUpdatedMs = (existing.updatedAt as Timestamp | undefined)?.toMillis() ?? 0;
      if (expectedUpdatedAtMs > 0 && serverUpdatedMs > expectedUpdatedAtMs) {
        throw new HttpsError("aborted", "Conflict: transaction was edited on another device.", existing);
      }

      const workerRef = userRoot.collection("workers").doc(existing.workerId);
      const workerSnap = await tx.get(workerRef);
      if (!workerSnap.exists) throw new HttpsError("not-found", "Worker not found.");
      const w = workerSnap.data()!;

      const credit = Number(w.totalCreditPaise || 0)
        - (existing.type === "CREDIT" ? Number(existing.amountPaise) : 0)
        + (type === "CREDIT" ? amountPaise : 0);
      const debit = Number(w.totalDebitPaise || 0)
        - (existing.type === "DEBIT" ? Number(existing.amountPaise) : 0)
        + (type === "DEBIT" ? amountPaise : 0);
      const payments = Number(w.totalPaymentsPaise || 0)
        - (existing.type === "PAYMENT" ? Number(existing.amountPaise) : 0)
        + (type === "PAYMENT" ? amountPaise : 0);
      const outstanding = computeBalance(Number(w.openingBalancePaise || 0), credit, debit, payments);

      tx.update(txRef, {
        type,
        amountPaise,
        date,
        time: clip(body.time, 8) || existing.time || "",
        description,
        workDetails: clip(body.workDetails, 300),
        paymentMethod: PAYMENT_METHODS.has(clip(body.paymentMethod, 32)) ? clip(body.paymentMethod, 32) : "",
        referenceNumber: clip(body.referenceNumber, 80),
        notes: clip(body.notes, 500),
        updatedBy: email,
        updatedAt: FieldValue.serverTimestamp(),
      });

      tx.update(workerRef, {
        totalCreditPaise: Math.max(0, credit),
        totalDebitPaise: Math.max(0, debit),
        totalPaymentsPaise: Math.max(0, payments),
        outstandingBalancePaise: outstanding,
        updatedAt: FieldValue.serverTimestamp(),
      });

      const logId = safeId("log");
      tx.set(userRoot.collection("auditLogs").doc(logId), {
        id: logId,
        ownerId: uid,
        action: "EDIT_TRANSACTION",
        entityType: "transaction",
        entityId: txId,
        summary: `Edited ${existing.txCode}: Rs.${(Number(existing.amountPaise) / 100).toFixed(2)} -> Rs.${(amountPaise / 100).toFixed(2)}`,
        actorUid: uid,
        actorEmail: email,
        createdAt: FieldValue.serverTimestamp(),
      });

      return { txId, txCode: existing.txCode, outstandingBalancePaise: outstanding };
    });
  }
);

export const reverseTransaction = onCall(
  { region: REGION, enforceAppCheck: true },
  async (request) => {
    const { uid, email } = requireOwner(request);
    const body = (request.data || {}) as Record<string, unknown>;
    const txId = clip(body.txId, 128);
    const reason = clip(body.reason, 240);
    if (!txId || !reason) throw new HttpsError("invalid-argument", "txId and reason are required.");

    const userRoot = db.collection("users").doc(uid);
    const txRef = userRoot.collection("transactions").doc(txId);

    return db.runTransaction(async (tx) => {
      const txSnap = await tx.get(txRef);
      if (!txSnap.exists) throw new HttpsError("not-found", "Transaction not found.");
      const existing = txSnap.data()!;
      if (existing.status === "reversed") {
        throw new HttpsError("failed-precondition", "Transaction is already reversed.");
      }

      const workerRef = userRoot.collection("workers").doc(existing.workerId);
      const workerSnap = await tx.get(workerRef);
      if (!workerSnap.exists) throw new HttpsError("not-found", "Worker not found.");
      const w = workerSnap.data()!;

      const credit = Math.max(0, Number(w.totalCreditPaise || 0) - (existing.type === "CREDIT" ? Number(existing.amountPaise) : 0));
      const debit = Math.max(0, Number(w.totalDebitPaise || 0) - (existing.type === "DEBIT" ? Number(existing.amountPaise) : 0));
      const payments = Math.max(0, Number(w.totalPaymentsPaise || 0) - (existing.type === "PAYMENT" ? Number(existing.amountPaise) : 0));
      const outstanding = computeBalance(Number(w.openingBalancePaise || 0), credit, debit, payments);

      tx.update(txRef, {
        status: "reversed",
        reversalReason: reason,
        updatedBy: email,
        updatedAt: FieldValue.serverTimestamp(),
      });
      tx.update(workerRef, {
        totalCreditPaise: credit,
        totalDebitPaise: debit,
        totalPaymentsPaise: payments,
        outstandingBalancePaise: outstanding,
        updatedAt: FieldValue.serverTimestamp(),
      });

      const logId = safeId("log");
      tx.set(userRoot.collection("auditLogs").doc(logId), {
        id: logId,
        ownerId: uid,
        action: "REVERSE_TRANSACTION",
        entityType: "transaction",
        entityId: txId,
        summary: `Reversed ${existing.txCode} — ${reason}`,
        actorUid: uid,
        actorEmail: email,
        createdAt: FieldValue.serverTimestamp(),
      });

      return { txId, txCode: existing.txCode, outstandingBalancePaise: outstanding };
    });
  }
);

export const batchTransactions = onCall(
  { region: REGION, enforceAppCheck: true },
  async (request) => {
    const { uid, email } = requireOwner(request);
    const items = (request.data as { items?: Record<string, unknown>[] })?.items ?? [];
    if (!Array.isArray(items) || items.length === 0 || items.length > 25) {
      throw new HttpsError("invalid-argument", "Provide between 1 and 25 batch items.");
    }

    const userRoot = db.collection("users").doc(uid);
    const profileRef = userRoot.collection("profile").doc("main");

    return db.runTransaction(async (tx) => {
      const profSnap = await tx.get(profileRef);
      let nextNum = Math.max(1, Number(profSnap.data()?.nextTxNumber || 1));
      const txCodes: string[] = [];

      for (const item of items) {
        const workerId = clip(item.workerId, 128);
        const type = clip(item.type, 16).toUpperCase();
        const amountPaise = assertPositivePaise(item.amountPaise);
        const date = clip(item.date, 10) || istTodayISO();
        const description = clip(item.description, 240);
        const clientRequestId = clip(item.clientRequestId, 100);
        if (!TX_TYPES.has(type) || !DATE_RE.test(date) || !description) {
          throw new HttpsError("invalid-argument", "Invalid batch item.");
        }

        const workerRef = userRoot.collection("workers").doc(workerId);
        const wSnap = await tx.get(workerRef);
        if (!wSnap.exists) throw new HttpsError("not-found", `Worker ${workerId} not found.`);
        const w = wSnap.data()!;

        if (clientRequestId) {
          const idemSnap = await tx.get(userRoot.collection("idempotencyKeys").doc(clientRequestId));
          if (idemSnap.exists) {
            txCodes.push(String(idemSnap.data()!.txCode));
            continue;
          }
        }

        const txCode = `BT-T${String(nextNum++).padStart(4, "0")}`;
        const txId = safeId("tx");
        const credit = Number(w.totalCreditPaise || 0) + (type === "CREDIT" ? amountPaise : 0);
        const debit = Number(w.totalDebitPaise || 0) + (type === "DEBIT" ? amountPaise : 0);
        const payments = Number(w.totalPaymentsPaise || 0) + (type === "PAYMENT" ? amountPaise : 0);
        const outstanding = computeBalance(Number(w.openingBalancePaise || 0), credit, debit, payments);

        tx.set(userRoot.collection("transactions").doc(txId), {
          id: txId, ownerId: uid, txCode, workerId,
          workerName: clip(w.fullName, 120), workerCode: clip(w.workerCode, 24), workerVillage: clip(w.village, 100),
          type, amountPaise, date, time: clip(item.time, 8), description,
          workDetails: clip(item.workDetails, 300), paymentMethod: clip(item.paymentMethod, 32),
          referenceNumber: clip(item.referenceNumber, 80), notes: clip(item.notes, 500),
          status: "active", reversalReason: "", clientRequestId,
          createdBy: email, updatedBy: email,
          createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp(),
        });
        tx.update(workerRef, {
          totalCreditPaise: credit, totalDebitPaise: debit, totalPaymentsPaise: payments,
          outstandingBalancePaise: outstanding, transactionCount: Number(w.transactionCount || 0) + 1,
          updatedAt: FieldValue.serverTimestamp(),
        });
        if (clientRequestId) {
          tx.set(userRoot.collection("idempotencyKeys").doc(clientRequestId), {
            txId, txCode, outstandingBalancePaise: outstanding, createdAt: FieldValue.serverTimestamp(),
          });
        }
        txCodes.push(txCode);
      }

      tx.update(profileRef, { nextTxNumber: nextNum, updatedAt: FieldValue.serverTimestamp() });
      return { txCodes };
    });
  }
);

export const recalculateWorkerBalance = onCall(
  { region: REGION, enforceAppCheck: true },
  async (request) => {
    const { uid, email } = requireOwner(request);
    const workerId = clip((request.data as Record<string, unknown>)?.workerId, 128);
    if (!workerId) throw new HttpsError("invalid-argument", "workerId is required.");

    const userRoot = db.collection("users").doc(uid);
    const workerRef = userRoot.collection("workers").doc(workerId);

    return db.runTransaction(async (tx) => {
      const wSnap = await tx.get(workerRef);
      if (!wSnap.exists) throw new HttpsError("not-found", "Worker not found.");
      const w = wSnap.data()!;
      const txSnap = await tx.get(userRoot.collection("transactions").where("workerId", "==", workerId));

      let credit = 0; let debit = 0; let payments = 0; let lastDate = "";
      txSnap.docs.forEach((doc) => {
        const d = doc.data();
        if (d.status === "reversed") return;
        const amt = Number(d.amountPaise || 0);
        if (d.type === "CREDIT") credit += amt;
        else if (d.type === "DEBIT") debit += amt;
        else if (d.type === "PAYMENT") payments += amt;
        if (d.date && String(d.date) > lastDate) lastDate = String(d.date);
      });
      const outstanding = computeBalance(Number(w.openingBalancePaise || 0), credit, debit, payments);

      tx.update(workerRef, {
        totalCreditPaise: credit, totalDebitPaise: debit, totalPaymentsPaise: payments,
        outstandingBalancePaise: outstanding, transactionCount: txSnap.size,
        lastTransactionDate: lastDate, updatedAt: FieldValue.serverTimestamp(),
      });

      const logId = safeId("log");
      tx.set(userRoot.collection("auditLogs").doc(logId), {
        id: logId, ownerId: uid, action: "VERIFY_RECALCULATE", entityType: "worker", entityId: workerId,
        summary: `Server recalculated balance for ${w.fullName}: Rs.${(outstanding / 100).toFixed(2)}`,
        actorUid: uid, actorEmail: email, createdAt: FieldValue.serverTimestamp(),
      });

      return { workerId, outstandingBalancePaise: outstanding, transactionCount: txSnap.size };
    });
  }
);

export const restoreBackupAtomic = onCall(
  { region: REGION, enforceAppCheck: true },
  async (request) => {
    const { uid, email } = requireOwner(request);
    const body = (request.data || {}) as {
      schemaVersion?: number;
      ownerId?: string;
      workers?: Record<string, unknown>[];
      transactions?: Record<string, unknown>[];
    };

    const schemaVersion = Number(body.schemaVersion || 1);
    if (schemaVersion > 3) {
      throw new HttpsError("failed-precondition", `Unsupported backup schemaVersion ${schemaVersion}.`);
    }
    if (body.ownerId && body.ownerId !== uid) {
      throw new HttpsError("permission-denied", "Backup ownerId does not match authenticated user.");
    }

    const userRoot = db.collection("users").doc(uid);
    const workers = Array.isArray(body.workers) ? body.workers : [];
    const txs = Array.isArray(body.transactions) ? body.transactions : [];

    // Atomic merge using Admin SDK transaction; existing IDs are skipped (never overwritten).
    return db.runTransaction(async (txn) => {
      let importedWorkers = 0;
      let importedTransactions = 0;

      for (const w of workers) {
        const id = clip(w.id, 128);
        if (!id) continue;
        const ref = userRoot.collection("workers").doc(id);
        const snap = await txn.get(ref);
        if (snap.exists) continue;
        txn.set(ref, {
          ...w, id, ownerId: uid,
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });
        importedWorkers++;
      }

      for (const t of txs) {
        const id = clip(t.id, 128);
        const amt = Number(t.amountPaise || 0);
        if (!id || !Number.isInteger(amt) || amt <= 0) continue;
        const ref = userRoot.collection("transactions").doc(id);
        const snap = await txn.get(ref);
        if (snap.exists) continue;
        txn.set(ref, {
          ...t, id, ownerId: uid,
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });
        importedTransactions++;
      }

      const logId = safeId("log");
      txn.set(userRoot.collection("auditLogs").doc(logId), {
        id: logId, ownerId: uid, action: "RESTORE_BACKUP", entityType: "backup", entityId: "restore",
        summary: `Atomic restore imported ${importedWorkers} worker(s) and ${importedTransactions} transaction(s)`,
        actorUid: uid, actorEmail: email, createdAt: FieldValue.serverTimestamp(),
      });

      return { importedWorkers, importedTransactions };
    });
  }
);

// =====================================================================
// APMC TRUSTED BACKEND CALLABLES (Cloud Functions v2, asia-south1)
// Integer paise & grams only; ownerId derived strictly from request.auth.uid.
// Balanced double-entry accounting_entries + append-only auditLogs.
// =====================================================================

const APMC_MASTER_COLLECTIONS = new Set(["farmers", "buyers", "commodities", "cash_bank_accounts"]);
const APMC_ALL_COLLECTIONS = [
  "farmers", "buyers", "commodities", "cash_bank_accounts",
  "arrivals", "arrival_weights", "sales", "sale_allocations",
  "farmer_settlements", "farmer_payments", "buyer_payments",
  "commission_records", "expenses", "accounting_entries",
];

function unitGramsFactor(unit: string): number {
  const u = unit.toLowerCase();
  if (u === "quintal" || u === "qtl") return 100_000;
  if (u === "tonne" || u === "mt") return 1_000_000;
  return 1_000;
}

function parseDecimalToScaled(raw: unknown, decimals: number): number | null {
  const s = String(raw ?? "").trim().replace(/,/g, "");
  if (!s) return null;
  const m = /^(\d+)(?:\.(\d+))?$/.exec(s);
  if (!m) return null;
  const whole = Number(m[1]);
  const fracRaw = m[2] || "";
  if (fracRaw.length > decimals) return null;
  const factor = Math.pow(10, decimals);
  const frac = Number(fracRaw.padEnd(decimals, "0"));
  const out = whole * factor + frac;
  return Number.isSafeInteger(out) ? out : null;
}

function parseWeightToGrams(raw: unknown, unit: string): number | null {
  const u = unit.toLowerCase();
  if (u === "kg") return parseDecimalToScaled(raw, 3);
  if (u === "quintal" || u === "qtl") {
    const v = parseDecimalToScaled(raw, 5);
    return v;
  }
  const scaled = parseDecimalToScaled(raw, 3);
  if (scaled === null) return null;
  const out = Math.round((scaled * unitGramsFactor(unit)) / 1000);
  return Number.isSafeInteger(out) ? out : null;
}

function parseRupeesToPaise(raw: unknown): number | null {
  return parseDecimalToScaled(raw, 2);
}

function computeLineGrossPaise(qtyGrams: number, ratePaisePerUnit: number, unit: string): number {
  const factor = unitGramsFactor(unit);
  return Math.round((qtyGrams * ratePaisePerUnit) / factor);
}

function safeCode(prefix: string): string {
  const rand = db.collection("_ids").doc().id.replace(/[^A-Za-z0-9]/g, "").slice(0, 6).toUpperCase();
  return `${prefix}-${rand}`;
}

export const upsertApmcMaster = onCall(
  { region: REGION, enforceAppCheck: true },
  async (request) => {
    const { uid, email } = requireOwner(request);
    const body = (request.data || {}) as { collection?: string; record?: Record<string, unknown> };
    const colName = clip(body.collection, 40);
    if (!APMC_MASTER_COLLECTIONS.has(colName)) {
      throw new HttpsError("invalid-argument", `Unsupported APMC master collection: ${colName}`);
    }
    const rec = body.record || {};
    const existingId = clip(rec.id, 128);
    const id = existingId || safeId(colName.slice(0, 3));
    const userRoot = db.collection("users").doc(uid);
    const ref = userRoot.collection(colName).doc(id);

    const payload: Record<string, unknown> = {
      ...rec,
      id,
      ownerId: uid,
      updatedAt: FieldValue.serverTimestamp(),
    };
    delete payload.createdAt;
    if (!existingId) {
      payload.createdAt = FieldValue.serverTimestamp();
      payload.status = clip(rec.status, 16) || "active";
    }

    await db.runTransaction(async (txn) => {
      const snap = await txn.get(ref);
      if (snap.exists && snap.data()?.ownerId !== uid) {
        throw new HttpsError("permission-denied", "Document does not belong to authenticated owner.");
      }
      if (snap.exists) {
        txn.update(ref, payload);
      } else {
        txn.set(ref, { ...payload, createdAt: FieldValue.serverTimestamp() });
      }
      const logId = safeId("aud");
      txn.set(userRoot.collection("auditLogs").doc(logId), {
        id: logId, ownerId: uid, action: `${colName}_${snap.exists ? "updated" : "created"}`,
        entityType: colName, entityId: id, summary: `Upserted ${colName}/${id}`,
        actorUid: uid, actorEmail: email, createdAt: FieldValue.serverTimestamp(),
      });
    });

    return { id, code: clip(rec.farmerCode || rec.buyerCode || rec.code || rec.accountCode, 32) };
  }
);

export const recordApmcSale = onCall(
  { region: REGION, enforceAppCheck: true },
  async (request) => {
    const { uid, email } = requireOwner(request);
    const body = (request.data || {}) as Record<string, unknown>;
    const arrivalId = clip(body.arrivalId, 128);
    const date = clip(body.date, 10) || istTodayISO();
    const unit = clip(body.unit, 16) || "kg";
    const idempotencyKey = clip(body.idempotencyKey, 120) || safeId("idemp");
    const rawAllocs = Array.isArray(body.allocations) ? body.allocations as Record<string, unknown>[] : [];

    if (!arrivalId) throw new HttpsError("invalid-argument", "arrivalId is required.");
    if (!DATE_RE.test(date)) throw new HttpsError("invalid-argument", "date must be YYYY-MM-DD.");
    if (rawAllocs.length === 0 || rawAllocs.length > 25) {
      throw new HttpsError("invalid-argument", "Provide between 1 and 25 buyer allocations.");
    }

    const otherDedPaise = Math.max(0, parseRupeesToPaise(body.otherDeductions || "0") ?? 0);
    const prepared = rawAllocs.map((a) => {
      const buyerId = clip(a.buyerId, 128);
      const qtyGrams = parseWeightToGrams(a.quantity, unit);
      const ratePaise = parseRupeesToPaise(a.rate);
      if (!buyerId || !qtyGrams || qtyGrams <= 0 || !ratePaise || ratePaise <= 0) {
        throw new HttpsError("invalid-argument", "Each buyer allocation requires buyerId, positive quantity, and explicit positive rate.");
      }
      const grossPaise = computeLineGrossPaise(qtyGrams, ratePaise, unit);
      if (grossPaise <= 0) throw new HttpsError("invalid-argument", "Computed line amount must be positive.");
      return { buyerId, qtyGrams, ratePaise, grossPaise, dueDate: clip(a.dueDate, 10) || date };
    });

    const totalQtyGrams = prepared.reduce((acc, p) => acc + p.qtyGrams, 0);
    const grossSalePaise = prepared.reduce((acc, p) => acc + p.grossPaise, 0);
    const userRoot = db.collection("users").doc(uid);
    const idemRef = userRoot.collection("idempotencyKeys").doc(`apmc_sale_${idempotencyKey}`);

    return db.runTransaction(async (txn) => {
      const idemSnap = await txn.get(idemRef);
      if (idemSnap.exists) {
        const prev = idemSnap.data()!;
        return { duplicate: true, saleId: prev.saleId, saleCode: prev.saleCode };
      }

      const arrRef = userRoot.collection("arrivals").doc(arrivalId);
      const arrSnap = await txn.get(arrRef);
      if (!arrSnap.exists) throw new HttpsError("not-found", "Arrival lot not found.");
      const arr = arrSnap.data()!;
      if (arr.ownerId !== uid) throw new HttpsError("permission-denied", "Arrival owner mismatch.");
      if (arr.status === "closed") throw new HttpsError("failed-precondition", "Cannot sell from a closed arrival.");
      if (totalQtyGrams > Number(arr.remainingWeightGrams || 0)) {
        throw new HttpsError("failed-precondition", "Allocated weight exceeds remaining arrival stock.");
      }

      const farmerRef = userRoot.collection("farmers").doc(String(arr.farmerId));
      const commRef = userRoot.collection("commodities").doc(String(arr.commodityId));
      const [farmerSnap, commSnap] = await Promise.all([txn.get(farmerRef), txn.get(commRef)]);
      if (!farmerSnap.exists || !commSnap.exists) {
        throw new HttpsError("not-found", "Linked farmer or commodity missing.");
      }
      const farmer = farmerSnap.data()!;
      const comm = commSnap.data()!;

      const uniqueBuyerIds = [...new Set(prepared.map((p) => p.buyerId))];
      const buyerMap = new Map<string, FirebaseFirestore.DocumentData>();
      for (const bId of uniqueBuyerIds) {
        const bSnap = await txn.get(userRoot.collection("buyers").doc(bId));
        if (!bSnap.exists || bSnap.data()?.ownerId !== uid) {
          throw new HttpsError("not-found", `Buyer ${bId} not found.`);
        }
        buyerMap.set(bId, bSnap.data()!);
      }

      const commType = String(comm.commissionType || "percent");
      const rateBps = Number(comm.commissionRateBps || 0);
      const fixedPaise = Number(comm.commissionFixedPaise || 0);
      let finalComm = 0;
      if (body.overrideCommission === true) {
        const reason = clip(body.overrideReason, 240);
        if (!reason) throw new HttpsError("invalid-argument", "overrideReason is required when overriding commission.");
        const ov = parseRupeesToPaise(body.overrideCommissionAmount);
        if (ov === null || ov < 0 || ov > grossSalePaise) {
          throw new HttpsError("invalid-argument", "Invalid overrideCommissionAmount.");
        }
        finalComm = ov;
      } else if (commType === "percent") {
        finalComm = Math.round((grossSalePaise * rateBps) / 10_000);
      } else if (commType === "fixed_per_sale") {
        finalComm = fixedPaise;
      } else {
        finalComm = Math.round((totalQtyGrams * fixedPaise) / unitGramsFactor(unit));
      }

      if (finalComm + otherDedPaise > grossSalePaise) {
        throw new HttpsError("failed-precondition", "Commission + deductions exceed gross sale amount.");
      }
      const netFarmerPayable = grossSalePaise - finalComm - otherDedPaise;

      const saleId = safeId("sal");
      const saleCode = safeCode("SAL");
      const settlementId = safeId("stl");
      const commRecordId = safeId("com");
      const entryId = safeId("jrn");
      const entryCode = safeCode("JRN");

      txn.set(userRoot.collection("sales").doc(saleId), {
        id: saleId, ownerId: uid, saleCode, arrivalId, arrivalCode: arr.arrivalCode || "",
        farmerId: arr.farmerId, farmerCode: farmer.farmerCode || "", farmerName: farmer.fullName || "",
        commodityId: arr.commodityId, commodityName: comm.name || "",
        date, unit, totalWeightGrams: totalQtyGrams, grossSalePaise,
        commissionType: commType, commissionRateBps: rateBps, commissionFixedPaise: fixedPaise,
        commissionPaise: finalComm, commissionOverridden: body.overrideCommission === true,
        overrideReason: clip(body.overrideReason, 240),
        otherDeductionsPaise: otherDedPaise, otherDeductionsNote: clip(body.otherDeductionsNote, 240),
        netFarmerPayablePaise: netFarmerPayable, allocationCount: prepared.length,
        notes: clip(body.notes, 500), status: "active", idempotencyKey, createdBy: email,
        createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp(),
      });

      const buyerDeltaG = new Map<string, number>();
      const buyerDeltaP = new Map<string, number>();
      const lines: Record<string, unknown>[] = [];

      for (const pa of prepared) {
        const b = buyerMap.get(pa.buyerId)!;
        const allocId = safeId("alc");
        txn.set(userRoot.collection("sale_allocations").doc(allocId), {
          id: allocId, ownerId: uid, saleId, saleCode, arrivalId,
          farmerId: arr.farmerId, farmerName: farmer.fullName || "",
          buyerId: pa.buyerId, buyerCode: b.buyerCode || "", buyerBusinessName: b.businessName || "",
          commodityId: arr.commodityId, commodityName: comm.name || "",
          date, dueDate: pa.dueDate, unit, quantityGrams: pa.qtyGrams,
          ratePaisePerUnit: pa.ratePaise, grossAmountPaise: pa.grossPaise,
          collectedPaise: 0, outstandingPaise: pa.grossPaise, status: "open",
          createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp(),
        });
        buyerDeltaG.set(pa.buyerId, (buyerDeltaG.get(pa.buyerId) || 0) + pa.qtyGrams);
        buyerDeltaP.set(pa.buyerId, (buyerDeltaP.get(pa.buyerId) || 0) + pa.grossPaise);
        lines.push({
          accountCode: "BUYER_RECEIVABLE", accountRefId: pa.buyerId, partyName: b.businessName || "",
          debitPaise: pa.grossPaise, creditPaise: 0, memo: `Sale ${saleCode}`,
        });
      }

      if (finalComm > 0) {
        lines.push({
          accountCode: "COMMISSION_INCOME", accountRefId: saleId, partyName: "APMC Commission",
          debitPaise: 0, creditPaise: finalComm, memo: `Commission ${saleCode}`,
        });
      }
      if (otherDedPaise > 0) {
        lines.push({
          accountCode: "OTHER_DEDUCTIONS", accountRefId: saleId, partyName: clip(body.otherDeductionsNote, 80) || "Deductions",
          debitPaise: 0, creditPaise: otherDedPaise, memo: `Deductions ${saleCode}`,
        });
      }
      if (netFarmerPayable > 0) {
        lines.push({
          accountCode: "FARMER_PAYABLE", accountRefId: String(arr.farmerId), partyName: farmer.fullName || "",
          debitPaise: 0, creditPaise: netFarmerPayable, memo: `Net payable ${saleCode}`,
        });
      }

      for (const bId of uniqueBuyerIds) {
        const b = buyerMap.get(bId)!;
        const newPurchase = Number(b.totalPurchasePaise || 0) + (buyerDeltaP.get(bId) || 0);
        txn.update(userRoot.collection("buyers").doc(bId), {
          totalPurchasedGrams: Number(b.totalPurchasedGrams || 0) + (buyerDeltaG.get(bId) || 0),
          totalPurchasePaise: newPurchase,
          outstandingReceivablePaise: newPurchase - Number(b.totalReceivedPaise || 0),
          purchaseCount: Number(b.purchaseCount || 0) + 1,
          lastActivityDate: date > String(b.lastActivityDate || "") ? date : String(b.lastActivityDate || ""),
          updatedAt: FieldValue.serverTimestamp(),
        });
      }

      const newSold = Number(arr.soldWeightGrams || 0) + totalQtyGrams;
      const newRem = Number(arr.netWeightGrams || 0) - newSold - Number(arr.reservedWeightGrams || 0);
      txn.update(arrRef, {
        soldWeightGrams: newSold,
        remainingWeightGrams: newRem,
        status: newRem === 0 ? "sold" : "partial",
        updatedAt: FieldValue.serverTimestamp(),
      });

      const newPayable = Number(farmer.totalPayablePaise || 0) + netFarmerPayable;
      txn.update(farmerRef, {
        totalSoldGrams: Number(farmer.totalSoldGrams || 0) + totalQtyGrams,
        totalGrossSalePaise: Number(farmer.totalGrossSalePaise || 0) + grossSalePaise,
        totalCommissionPaise: Number(farmer.totalCommissionPaise || 0) + finalComm,
        totalDeductionsPaise: Number(farmer.totalDeductionsPaise || 0) + otherDedPaise,
        totalPayablePaise: newPayable,
        outstandingPayablePaise: newPayable - Number(farmer.totalPaidPaise || 0),
        saleCount: Number(farmer.saleCount || 0) + 1,
        lastActivityDate: date > String(farmer.lastActivityDate || "") ? date : String(farmer.lastActivityDate || ""),
        updatedAt: FieldValue.serverTimestamp(),
      });

      txn.set(userRoot.collection("farmer_settlements").doc(settlementId), {
        id: settlementId, ownerId: uid, settlementCode: safeCode("STL"), saleId, saleCode,
        arrivalId, farmerId: arr.farmerId, farmerCode: farmer.farmerCode || "", farmerName: farmer.fullName || "",
        commodityName: comm.name || "", date, grossSalePaise, commissionPaise: finalComm,
        otherDeductionsPaise: otherDedPaise, netPayablePaise: netFarmerPayable, status: "active",
        createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp(),
      });

      txn.set(userRoot.collection("commission_records").doc(commRecordId), {
        id: commRecordId, ownerId: uid, saleId, saleCode, arrivalId,
        farmerId: arr.farmerId, farmerName: farmer.fullName || "",
        commodityId: arr.commodityId, commodityName: comm.name || "", date,
        grossSalePaise, commissionType: commType, commissionRateBps: rateBps,
        commissionFixedPaise: fixedPaise, commissionPaise: finalComm,
        overridden: body.overrideCommission === true, overrideReason: clip(body.overrideReason, 240),
        status: "active", createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp(),
      });

      txn.set(userRoot.collection("accounting_entries").doc(entryId), {
        id: entryId, ownerId: uid, entryCode, date, refType: "sale", refId: saleId,
        description: `Sale ${saleCode} (${comm.name || ""})`,
        totalDebitPaise: grossSalePaise, totalCreditPaise: grossSalePaise, lines,
        isReversal: false, reversesEntryId: "", status: "posted", createdBy: email,
        createdAt: FieldValue.serverTimestamp(),
      });

      const audId = safeId("aud");
      txn.set(userRoot.collection("auditLogs").doc(audId), {
        id: audId, ownerId: uid, action: "sale_created", entityType: "sale", entityId: saleId,
        summary: `Sale ${saleCode}: Rs.${(grossSalePaise / 100).toFixed(2)} (${prepared.length} buyer(s))`,
        actorUid: uid, actorEmail: email, createdAt: FieldValue.serverTimestamp(),
      });

      txn.set(idemRef, { saleId, saleCode, createdAt: FieldValue.serverTimestamp() });
      return { duplicate: false, saleId, saleCode, grossSalePaise, commissionPaise: finalComm, netFarmerPayablePaise: netFarmerPayable };
    });
  }
);

export const reverseApmcSale = onCall(
  { region: REGION, enforceAppCheck: true },
  async (request) => {
    const { uid, email } = requireOwner(request);
    const body = (request.data || {}) as Record<string, unknown>;
    const saleId = clip(body.saleId, 128);
    const reason = clip(body.reason, 240) || "Reversed by owner";
    const restoreStock = body.restoreStock !== false;
    const expectedUpdatedAtMs = Number(body.expectedUpdatedAtMs || 0);
    if (!saleId) throw new HttpsError("invalid-argument", "saleId is required.");

    const userRoot = db.collection("users").doc(uid);
    const saleRef = userRoot.collection("sales").doc(saleId);
    const [allocSnap, settleSnap, commSnap, jrnSnap] = await Promise.all([
      userRoot.collection("sale_allocations").where("ownerId", "==", uid).where("saleId", "==", saleId).get(),
      userRoot.collection("farmer_settlements").where("ownerId", "==", uid).where("saleId", "==", saleId).get(),
      userRoot.collection("commission_records").where("ownerId", "==", uid).where("saleId", "==", saleId).get(),
      userRoot.collection("accounting_entries").where("ownerId", "==", uid).where("refId", "==", saleId).get(),
    ]);
    if (allocSnap.docs.some((d) => Number(d.data().collectedPaise || 0) > 0)) {
      throw new HttpsError("failed-precondition", "Reverse buyer payments allocated to this sale first.");
    }

    return db.runTransaction(async (txn) => {
      const sSnap = await txn.get(saleRef);
      if (!sSnap.exists) throw new HttpsError("not-found", "Sale not found.");
      const sale = sSnap.data()!;
      if (sale.status === "reversed") throw new HttpsError("failed-precondition", "Sale is already reversed.");
      const serverMs = (sale.updatedAt as Timestamp | undefined)?.toMillis() ?? 0;
      if (expectedUpdatedAtMs > 0 && serverMs > expectedUpdatedAtMs) {
        throw new HttpsError("aborted", "Sale was modified on another device.", sale);
      }

      const arrRef = userRoot.collection("arrivals").doc(String(sale.arrivalId));
      const farmerRef = userRoot.collection("farmers").doc(String(sale.farmerId));
      const [arrSnap, farmerSnap] = await Promise.all([txn.get(arrRef), txn.get(farmerRef)]);
      if (!arrSnap.exists || !farmerSnap.exists) throw new HttpsError("not-found", "Linked arrival or farmer missing.");
      const arr = arrSnap.data()!;
      const farmer = farmerSnap.data()!;

      const buyerIds = [...new Set(allocSnap.docs.map((d) => String(d.data().buyerId)))];
      const buyerDocs = new Map<string, FirebaseFirestore.DocumentData>();
      for (const bId of buyerIds) {
        const bSnap = await txn.get(userRoot.collection("buyers").doc(bId));
        if (bSnap.exists) buyerDocs.set(bId, bSnap.data()!);
      }

      txn.update(saleRef, { status: "reversed", reversalReason: reason, stockRestoredOnReversal: restoreStock, updatedAt: FieldValue.serverTimestamp() });
      allocSnap.docs.forEach((d) => txn.update(d.ref, { status: "reversed", outstandingPaise: 0, updatedAt: FieldValue.serverTimestamp() }));
      settleSnap.docs.forEach((d) => txn.update(d.ref, { status: "reversed", updatedAt: FieldValue.serverTimestamp() }));
      commSnap.docs.forEach((d) => txn.update(d.ref, { status: "reversed", updatedAt: FieldValue.serverTimestamp() }));

      if (restoreStock) {
        const newSold = Math.max(0, Number(arr.soldWeightGrams || 0) - Number(sale.totalWeightGrams || 0));
        const newRem = Number(arr.netWeightGrams || 0) - newSold - Number(arr.reservedWeightGrams || 0);
        txn.update(arrRef, {
          soldWeightGrams: newSold, remainingWeightGrams: newRem,
          status: arr.status === "closed" ? "closed" : newSold === 0 ? "open" : newRem === 0 ? "sold" : "partial",
          updatedAt: FieldValue.serverTimestamp(),
        });
      }

      const newPayable = Math.max(0, Number(farmer.totalPayablePaise || 0) - Number(sale.netFarmerPayablePaise || 0));
      txn.update(farmerRef, {
        totalSoldGrams: Math.max(0, Number(farmer.totalSoldGrams || 0) - Number(sale.totalWeightGrams || 0)),
        totalGrossSalePaise: Math.max(0, Number(farmer.totalGrossSalePaise || 0) - Number(sale.grossSalePaise || 0)),
        totalCommissionPaise: Math.max(0, Number(farmer.totalCommissionPaise || 0) - Number(sale.commissionPaise || 0)),
        totalDeductionsPaise: Math.max(0, Number(farmer.totalDeductionsPaise || 0) - Number(sale.otherDeductionsPaise || 0)),
        totalPayablePaise: newPayable,
        outstandingPayablePaise: newPayable - Number(farmer.totalPaidPaise || 0),
        updatedAt: FieldValue.serverTimestamp(),
      });

      for (const bId of buyerIds) {
        const b = buyerDocs.get(bId);
        if (!b) continue;
        const deltaG = allocSnap.docs.filter((d) => d.data().buyerId === bId).reduce((a, d) => a + Number(d.data().quantityGrams || 0), 0);
        const deltaP = allocSnap.docs.filter((d) => d.data().buyerId === bId).reduce((a, d) => a + Number(d.data().grossAmountPaise || 0), 0);
        const nextP = Math.max(0, Number(b.totalPurchasePaise || 0) - deltaP);
        txn.update(userRoot.collection("buyers").doc(bId), {
          totalPurchasedGrams: Math.max(0, Number(b.totalPurchasedGrams || 0) - deltaG),
          totalPurchasePaise: nextP,
          outstandingReceivablePaise: nextP - Number(b.totalReceivedPaise || 0),
          updatedAt: FieldValue.serverTimestamp(),
        });
      }

      const origJrn = jrnSnap.docs.find((d) => d.data().refType === "sale");
      if (origJrn) {
        const revLines = ((origJrn.data().lines || []) as Record<string, unknown>[]).map((l) => ({
          ...l, debitPaise: l.creditPaise, creditPaise: l.debitPaise, memo: `Reversal: ${l.memo || ""}`,
        }));
        const revId = safeId("jrn");
        txn.set(userRoot.collection("accounting_entries").doc(revId), {
          id: revId, ownerId: uid, entryCode: safeCode("JRN"), date: istTodayISO(),
          refType: "reversal", refId: saleId, description: `Reversal of ${sale.saleCode}: ${reason}`,
          totalDebitPaise: origJrn.data().totalDebitPaise, totalCreditPaise: origJrn.data().totalCreditPaise,
          lines: revLines, isReversal: true, reversesEntryId: origJrn.id, status: "posted", createdBy: email,
          createdAt: FieldValue.serverTimestamp(),
        });
      }

      const audId = safeId("aud");
      txn.set(userRoot.collection("auditLogs").doc(audId), {
        id: audId, ownerId: uid, action: "sale_reversed", entityType: "sale", entityId: saleId,
        summary: `Reversed sale ${sale.saleCode}: ${reason}`, actorUid: uid, actorEmail: email,
        createdAt: FieldValue.serverTimestamp(),
      });
      return { saleId, saleCode: sale.saleCode };
    });
  }
);

export const recordApmcFarmerPayment = onCall(
  { region: REGION, enforceAppCheck: true },
  async (request) => {
    const { uid, email } = requireOwner(request);
    const body = (request.data || {}) as Record<string, unknown>;
    const farmerId = clip(body.farmerId, 128);
    const accountId = clip(body.accountId, 128);
    const amountPaise = assertPositivePaise(body.amountPaise);
    const date = clip(body.date, 10) || istTodayISO();
    const idempotencyKey = clip(body.idempotencyKey, 120) || safeId("idemp");
    if (!farmerId || !accountId) throw new HttpsError("invalid-argument", "farmerId and accountId are required.");

    const userRoot = db.collection("users").doc(uid);
    const idemRef = userRoot.collection("idempotencyKeys").doc(`apmc_fpay_${idempotencyKey}`);

    return db.runTransaction(async (txn) => {
      const idemSnap = await txn.get(idemRef);
      if (idemSnap.exists) return { duplicate: true, ...idemSnap.data() };

      const fRef = userRoot.collection("farmers").doc(farmerId);
      const aRef = userRoot.collection("cash_bank_accounts").doc(accountId);
      const [fSnap, aSnap] = await Promise.all([txn.get(fRef), txn.get(aRef)]);
      if (!fSnap.exists || !aSnap.exists) throw new HttpsError("not-found", "Farmer or account not found.");
      const f = fSnap.data()!;
      const a = aSnap.data()!;

      const payId = safeId("fpay");
      const payCode = safeCode("FPY");
      txn.set(userRoot.collection("farmer_payments").doc(payId), {
        id: payId, ownerId: uid, paymentCode: payCode, farmerId, farmerCode: f.farmerCode || "",
        farmerName: f.fullName || "", accountId, accountName: a.name || "", date, amountPaise,
        paymentMethod: clip(body.paymentMethod, 32) || "Cash",
        referenceNumber: clip(body.referenceNumber, 80), isAdvance: body.isAdvance === true,
        notes: clip(body.notes, 500), status: "active", idempotencyKey, createdBy: email,
        createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp(),
      });
      const newPaid = Number(f.totalPaidPaise || 0) + amountPaise;
      txn.update(fRef, {
        totalPaidPaise: newPaid,
        outstandingPayablePaise: Number(f.totalPayablePaise || 0) - newPaid,
        paymentCount: Number(f.paymentCount || 0) + 1,
        updatedAt: FieldValue.serverTimestamp(),
      });
      txn.update(aRef, {
        currentBalancePaise: Number(a.currentBalancePaise || 0) - amountPaise,
        updatedAt: FieldValue.serverTimestamp(),
      });
      const acctCode = String(a.accountType || "cash").toLowerCase() === "cash" ? "CASH" : "BANK";
      const jrnId = safeId("jrn");
      txn.set(userRoot.collection("accounting_entries").doc(jrnId), {
        id: jrnId, ownerId: uid, entryCode: safeCode("JRN"), date, refType: "farmer_payment", refId: payId,
        description: `Paid Rs.${(amountPaise / 100).toFixed(2)} to ${f.fullName}`,
        totalDebitPaise: amountPaise, totalCreditPaise: amountPaise,
        lines: [
          { accountCode: "FARMER_PAYABLE", accountRefId: farmerId, partyName: f.fullName || "", debitPaise: amountPaise, creditPaise: 0, memo: payCode },
          { accountCode: acctCode, accountRefId: accountId, partyName: a.name || "", debitPaise: 0, creditPaise: amountPaise, memo: payCode },
        ],
        isReversal: false, reversesEntryId: "", status: "posted", createdBy: email,
        createdAt: FieldValue.serverTimestamp(),
      });
      const audId = safeId("aud");
      txn.set(userRoot.collection("auditLogs").doc(audId), {
        id: audId, ownerId: uid, action: "farmer_payment_created", entityType: "farmer_payment", entityId: payId,
        summary: `Paid Rs.${(amountPaise / 100).toFixed(2)} to ${f.fullName}`, actorUid: uid, actorEmail: email,
        createdAt: FieldValue.serverTimestamp(),
      });
      txn.set(idemRef, { paymentId: payId, paymentCode: payCode, createdAt: FieldValue.serverTimestamp() });
      return { duplicate: false, paymentId: payId, paymentCode: payCode };
    });
  }
);

export const recordApmcBuyerPayment = onCall(
  { region: REGION, enforceAppCheck: true },
  async (request) => {
    const { uid, email } = requireOwner(request);
    const body = (request.data || {}) as Record<string, unknown>;
    const buyerId = clip(body.buyerId, 128);
    const accountId = clip(body.accountId, 128);
    const amountPaise = assertPositivePaise(body.amountPaise);
    const date = clip(body.date, 10) || istTodayISO();
    const idempotencyKey = clip(body.idempotencyKey, 120) || safeId("idemp");
    if (!buyerId || !accountId) throw new HttpsError("invalid-argument", "buyerId and accountId are required.");

    const userRoot = db.collection("users").doc(uid);
    const idemRef = userRoot.collection("idempotencyKeys").doc(`apmc_bpay_${idempotencyKey}`);
    const openAllocsSnap = await userRoot.collection("sale_allocations")
      .where("ownerId", "==", uid).where("buyerId", "==", buyerId).get();
    const candidateRefs = openAllocsSnap.docs
      .filter((d) => {
        const s = String(d.data().status || "");
        return s !== "paid" && s !== "reversed" && Number(d.data().outstandingPaise || 0) > 0;
      })
      .sort((x, y) => String(x.data().dueDate || "").localeCompare(String(y.data().dueDate || "")))
      .slice(0, 25)
      .map((d) => d.ref);

    return db.runTransaction(async (txn) => {
      const idemSnap = await txn.get(idemRef);
      if (idemSnap.exists) return { duplicate: true, ...idemSnap.data() };

      const bRef = userRoot.collection("buyers").doc(buyerId);
      const aRef = userRoot.collection("cash_bank_accounts").doc(accountId);
      const [bSnap, aSnap] = await Promise.all([txn.get(bRef), txn.get(aRef)]);
      if (!bSnap.exists || !aSnap.exists) throw new HttpsError("not-found", "Buyer or account not found.");
      const b = bSnap.data()!;
      const a = aSnap.data()!;

      let remaining = amountPaise;
      const applied: Record<string, unknown>[] = [];
      for (const ref of candidateRefs) {
        if (remaining <= 0) break;
        const alSnap = await txn.get(ref);
        if (!alSnap.exists) continue;
        const al = alSnap.data()!;
        const out = Number(al.outstandingPaise || 0);
        if (out <= 0 || al.status === "reversed") continue;
        const apply = Math.min(remaining, out);
        const newCol = Number(al.collectedPaise || 0) + apply;
        const newOut = Number(al.grossAmountPaise || 0) - newCol;
        txn.update(ref, { collectedPaise: newCol, outstandingPaise: newOut, status: newOut === 0 ? "paid" : "partial", updatedAt: FieldValue.serverTimestamp() });
        applied.push({ allocationId: alSnap.id, saleId: al.saleId, saleCode: al.saleCode, appliedPaise: apply });
        remaining -= apply;
      }

      const payId = safeId("bpay");
      const payCode = safeCode("BPY");
      txn.set(userRoot.collection("buyer_payments").doc(payId), {
        id: payId, ownerId: uid, paymentCode: payCode, buyerId, buyerCode: b.buyerCode || "",
        buyerBusinessName: b.businessName || "", accountId, accountName: a.name || "",
        date, amountPaise, allocatedPaise: amountPaise - remaining, unallocatedPaise: remaining,
        paymentMethod: clip(body.paymentMethod, 32) || "Cash",
        referenceNumber: clip(body.referenceNumber, 80), allocations: applied,
        notes: clip(body.notes, 500), status: "active", idempotencyKey, createdBy: email,
        createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp(),
      });
      const newRec = Number(b.totalReceivedPaise || 0) + amountPaise;
      txn.update(bRef, {
        totalReceivedPaise: newRec,
        outstandingReceivablePaise: Number(b.totalPurchasePaise || 0) - newRec,
        paymentCount: Number(b.paymentCount || 0) + 1,
        updatedAt: FieldValue.serverTimestamp(),
      });
      txn.update(aRef, {
        currentBalancePaise: Number(a.currentBalancePaise || 0) + amountPaise,
        updatedAt: FieldValue.serverTimestamp(),
      });
      const acctCode = String(a.accountType || "cash").toLowerCase() === "cash" ? "CASH" : "BANK";
      const jrnId = safeId("jrn");
      txn.set(userRoot.collection("accounting_entries").doc(jrnId), {
        id: jrnId, ownerId: uid, entryCode: safeCode("JRN"), date, refType: "buyer_payment", refId: payId,
        description: `Collected Rs.${(amountPaise / 100).toFixed(2)} from ${b.businessName}`,
        totalDebitPaise: amountPaise, totalCreditPaise: amountPaise,
        lines: [
          { accountCode: acctCode, accountRefId: accountId, partyName: a.name || "", debitPaise: amountPaise, creditPaise: 0, memo: payCode },
          { accountCode: "BUYER_RECEIVABLE", accountRefId: buyerId, partyName: b.businessName || "", debitPaise: 0, creditPaise: amountPaise, memo: payCode },
        ],
        isReversal: false, reversesEntryId: "", status: "posted", createdBy: email,
        createdAt: FieldValue.serverTimestamp(),
      });
      const audId = safeId("aud");
      txn.set(userRoot.collection("auditLogs").doc(audId), {
        id: audId, ownerId: uid, action: "buyer_payment_created", entityType: "buyer_payment", entityId: payId,
        summary: `Collected Rs.${(amountPaise / 100).toFixed(2)} from ${b.businessName}`, actorUid: uid, actorEmail: email,
        createdAt: FieldValue.serverTimestamp(),
      });
      txn.set(idemRef, { paymentId: payId, paymentCode: payCode, createdAt: FieldValue.serverTimestamp() });
      return { duplicate: false, paymentId: payId, paymentCode: payCode };
    });
  }
);

export const recordApmcExpense = onCall(
  { region: REGION, enforceAppCheck: true },
  async (request) => {
    const { uid, email } = requireOwner(request);
    const body = (request.data || {}) as Record<string, unknown>;
    const kind = clip(body.kind, 20) === "other_income" ? "other_income" : "expense";
    const category = clip(body.category, 80);
    const description = clip(body.description, 240);
    const accountId = clip(body.accountId, 128);
    const amountPaise = assertPositivePaise(body.amountPaise);
    const date = clip(body.date, 10) || istTodayISO();
    const idempotencyKey = clip(body.idempotencyKey, 120) || safeId("idemp");
    if (!category || !description || !accountId) {
      throw new HttpsError("invalid-argument", "category, description, and accountId are required.");
    }

    const userRoot = db.collection("users").doc(uid);
    const idemRef = userRoot.collection("idempotencyKeys").doc(`apmc_exp_${idempotencyKey}`);

    return db.runTransaction(async (txn) => {
      const idemSnap = await txn.get(idemRef);
      if (idemSnap.exists) return { duplicate: true, ...idemSnap.data() };

      const aRef = userRoot.collection("cash_bank_accounts").doc(accountId);
      const aSnap = await txn.get(aRef);
      if (!aSnap.exists) throw new HttpsError("not-found", "Account not found.");
      const a = aSnap.data()!;

      const expId = safeId("exp");
      const expCode = safeCode(kind === "expense" ? "EXP" : "INC");
      txn.set(userRoot.collection("expenses").doc(expId), {
        id: expId, ownerId: uid, expenseCode: expCode, kind, category,
        accountId, accountName: a.name || "", date, amountPaise,
        paymentMethod: clip(body.paymentMethod, 32) || "Cash",
        referenceNumber: clip(body.referenceNumber, 80), description,
        notes: clip(body.notes, 500), status: "active", idempotencyKey, createdBy: email,
        createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp(),
      });
      const delta = kind === "expense" ? -amountPaise : amountPaise;
      txn.update(aRef, { currentBalancePaise: Number(a.currentBalancePaise || 0) + delta, updatedAt: FieldValue.serverTimestamp() });
      const acctCode = String(a.accountType || "cash").toLowerCase() === "cash" ? "CASH" : "BANK";
      const lines = kind === "expense"
        ? [
          { accountCode: "EXPENSE", accountRefId: expId, partyName: category, debitPaise: amountPaise, creditPaise: 0, memo: expCode },
          { accountCode: acctCode, accountRefId: accountId, partyName: a.name || "", debitPaise: 0, creditPaise: amountPaise, memo: expCode },
        ]
        : [
          { accountCode: acctCode, accountRefId: accountId, partyName: a.name || "", debitPaise: amountPaise, creditPaise: 0, memo: expCode },
          { accountCode: "OTHER_INCOME", accountRefId: expId, partyName: category, debitPaise: 0, creditPaise: amountPaise, memo: expCode },
        ];
      const jrnId = safeId("jrn");
      txn.set(userRoot.collection("accounting_entries").doc(jrnId), {
        id: jrnId, ownerId: uid, entryCode: safeCode("JRN"), date, refType: kind, refId: expId,
        description: `${kind}: ${description}`, totalDebitPaise: amountPaise, totalCreditPaise: amountPaise,
        lines, isReversal: false, reversesEntryId: "", status: "posted", createdBy: email,
        createdAt: FieldValue.serverTimestamp(),
      });
      const audId = safeId("aud");
      txn.set(userRoot.collection("auditLogs").doc(audId), {
        id: audId, ownerId: uid, action: `${kind}_created`, entityType: "expense", entityId: expId,
        summary: `${kind.toUpperCase()} ${expCode}: Rs.${(amountPaise / 100).toFixed(2)}`, actorUid: uid, actorEmail: email,
        createdAt: FieldValue.serverTimestamp(),
      });
      txn.set(idemRef, { expenseId: expId, expenseCode: expCode, createdAt: FieldValue.serverTimestamp() });
      return { duplicate: false, expenseId: expId, expenseCode: expCode };
    });
  }
);

export const restoreFullBackupAtomic = onCall(
  { region: REGION, enforceAppCheck: true },
  async (request) => {
    const { uid, email } = requireOwner(request);
    const body = (request.data || {}) as {
      schemaVersion?: number;
      ownerId?: string;
      workers?: Record<string, unknown>[];
      transactions?: Record<string, unknown>[];
      apmc?: Record<string, Record<string, unknown>[]>;
    };
    const schemaVersion = Number(body.schemaVersion || 1);
    if (schemaVersion > 3) {
      throw new HttpsError("failed-precondition", `Unsupported backup schemaVersion ${schemaVersion}.`);
    }
    if (body.ownerId && body.ownerId !== uid) {
      throw new HttpsError("permission-denied", "Backup ownerId does not match authenticated user.");
    }
    const userRoot = db.collection("users").doc(uid);
    const workers = Array.isArray(body.workers) ? body.workers : [];
    const txs = Array.isArray(body.transactions) ? body.transactions : [];
    const apmc = body.apmc && typeof body.apmc === "object" ? body.apmc : {};

    let importedWorkers = 0;
    let importedTransactions = 0;
    let importedApmc = 0;

    // Non-overwriting chunked batch restore for Worker + all 14 APMC collections
    const writes: Array<{ ref: FirebaseFirestore.DocumentReference; data: Record<string, unknown>; kind: "w" | "t" | "a" }> = [];
    for (const w of workers) {
      const id = clip(w.id, 128);
      if (!id) continue;
      const ref = userRoot.collection("workers").doc(id);
      if ((await ref.get()).exists) continue;
      writes.push({ ref, data: { ...w, id, ownerId: uid, createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp() }, kind: "w" });
    }
    for (const t of txs) {
      const id = clip(t.id, 128);
      const amt = Number(t.amountPaise || 0);
      if (!id || !Number.isInteger(amt) || amt <= 0) continue;
      const ref = userRoot.collection("transactions").doc(id);
      if ((await ref.get()).exists) continue;
      writes.push({ ref, data: { ...t, id, ownerId: uid, createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp() }, kind: "t" });
    }
    for (const colName of APMC_ALL_COLLECTIONS) {
      const list = Array.isArray(apmc[colName]) ? apmc[colName] : [];
      for (const item of list) {
        const id = clip(item.id, 128);
        if (!id) continue;
        const ref = userRoot.collection(colName).doc(id);
        if ((await ref.get()).exists) continue;
        const docData: Record<string, unknown> = { ...item, id, ownerId: uid };
        const createdMs = Number(docData.createdAtMs || 0);
        const updatedMs = Number(docData.updatedAtMs || 0);
        delete docData.createdAtMs;
        delete docData.updatedAtMs;
        docData.createdAt = createdMs > 0 ? Timestamp.fromMillis(createdMs) : FieldValue.serverTimestamp();
        docData.updatedAt = updatedMs > 0 ? Timestamp.fromMillis(updatedMs) : FieldValue.serverTimestamp();
        writes.push({ ref, data: docData, kind: "a" });
      }
    }

    for (let i = 0; i < writes.length; i += 400) {
      const batch = db.batch();
      writes.slice(i, i + 400).forEach((w) => {
        batch.set(w.ref, w.data);
        if (w.kind === "w") importedWorkers++;
        else if (w.kind === "t") importedTransactions++;
        else importedApmc++;
      });
      await batch.commit();
    }

    const logId = safeId("log");
    await userRoot.collection("auditLogs").doc(logId).set({
      id: logId, ownerId: uid, action: "RESTORE_FULL_BACKUP_V3", entityType: "backup", entityId: "restore_v3",
      summary: `Full v${schemaVersion} restore imported ${importedWorkers}w, ${importedTransactions}tx, ${importedApmc} APMC record(s)`,
      actorUid: uid, actorEmail: email, createdAt: FieldValue.serverTimestamp(),
    });

    return { importedWorkers, importedTransactions, importedApmc };
  }
);
