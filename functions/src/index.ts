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
    if (schemaVersion > 2) {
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
