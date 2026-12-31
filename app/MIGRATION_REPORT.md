# Migration Report — Bharat Traders Hisab

**Date:** 2026-12-30  
**Target Project:** `Bharat-Traders-update` (Native Android Kotlin + Jetpack Compose at `/app/applet`)  
**Application ID:** `com.aistudio.bharattraders.hisabq` (`namespace = "com.example"`)

## Summary of Completed Upgrades

All functional modules from the reference implementation plus all audit gap closures (Phases 1–6) are integrated into the native Android codebase:

1. **Schema v3 Complete Encrypted Backup & Restore (Phase 1 — P0)**
   - Added `ApmcBackupCodec.kt` covering all 14 APMC Firestore collections (`farmers`, `buyers`, `commodities`, `cash_bank_accounts`, `arrivals`, `arrival_weights`, `sales`, `sale_allocations`, `farmer_settlements`, `farmer_payments`, `buyer_payments`, `commission_records`, `expenses`, `accounting_entries`).
   - Updated `ExportService.kt` to schema v3 with PBKDF2WithHmacSHA256 (210,000 iterations), AES-256-GCM, SHA-256 plaintext/ciphertext checksums, and v1/v2 backward-compatible decode.
   - Added pre-restore validation & diff preview (`BackupRestorePreview`), non-overwriting chunked restore, and v3 single-file Drive `PATCH` auto-backup in `DriveAutoBackupWorker.kt`.

2. **APMC Offline Queue & Cloud Functions v2 (Phase 2 — P0)**
   - Upgraded `OfflineQueueDatabase.kt` to version 2 with `MIGRATION_1_2` and `offline_apmc_queue` table.
   - Added `ApmcOfflineSyncRepository.kt` with idempotency keys, FIFO ordering, conflict detection (`detectReversalConflict`), and 7 trusted backend callables wired in `TrustedLedgerBackend.kt`.
   - Added offline/pending/conflict banner, queue status summary card, and queue review dialog in `ApmcHubScreen.kt`.
   - Added 7 Cloud Functions v2 APMC endpoints in `functions/src/index.ts` (code complete, undeployed).

3. **Multi-Buyer AI `record_sale` Tool (Phase 3 — P1)**
   - Updated `ApmcAiToolSchemas.kt` and `ApmcAiToolExecutor.kt` to accept an `allocations` array of multiple buyers in ONE `UniversalPendingOp` confirmation card with explicit positive rates, stock-limit enforcement, exact integer-paise totals via `ApmcMath`, combined staleness hash, and Firestore read-back verification (`verifySalePersisted`).

4. **Universal Missing-Record Workflow for Workers & APMC Masters (Phase 4 — P1)**
   - Added `PendingWorkflowCodec.kt` with full JSON persistence and nested indexed array patching (`allocations[1].buyerNameOrId`, `items[0].workerId`).
   - Extended `AiToolExecutor.handleAddTransaction` to emit `MISSING_DEPENDENCY` with `WorkflowDependencyKind.WORKER` when a referenced worker is missing (never confusing Farmers/Buyers with Workers).
   - Updated `AiAccountantViewModel.kt` to persist and restore `_activeWorkflow` across restarts and stage a **separate** confirmation card for the resumed financial operation after master record creation.

5. **Persistent Confirmation Cards for All Consequential Actions (Phase 5 — P1)**
   - Added `PendingActionCodec.kt` covering all 13 `AiPendingAction` subtypes with `ownerId`, `createdAtMs`, `expiresAtMs` (10-minute safety TTL), and `validateBeforeExecute` (single-use, owner mismatch, expiry, and replay guards).
   - Persisted both `universalOps` and `pendingActions` in `AiChatRepository.kt` (`metaJson`, local cache, and offline queue).

6. **Complete Trilingual Localization (Phase 6 — P2)**
   - Expanded `ApmcStrings.kt` to **170 keys** each for EN, GU, and HI (exact 100% key and placeholder parity).
   - Replaced remaining hardcoded English labels in `ApmcPartiesSection.kt`, `ApmcOperationsSection.kt`, `ApmcFinanceSection.kt`, `ApmcComponents.kt`, and `UniversalConfirmCard.kt`.
   - Preserved **457 / 457 / 457** key parity in `StringsEn.kt`, `StringsGu.kt`, and `StringsHi.kt`.

## Verification Status

- `compile_applet`: **BUILD SUCCESSFUL**
- `./gradlew :app:testDebugUnitTest --console=plain`: **56 / 56 passed**
- `firestore.test.js` (emulator `127.0.0.1:8085`): **7 / 7 passed**
- No deployments or GitHub pushes performed.
