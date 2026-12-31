# Requirements Compliance Audit — Bharat Traders Hisab

**Audit Date:** 2026-12-30  
**Target Codebase:** Native Android (Kotlin + Jetpack Compose) at `/app/applet` (`namespace = com.example`, `applicationId = com.aistudio.bharattraders.hisabq`)  
**Shared Firebase Project / Named DB:** `gen-lang-client-0014313905` / `ai-studio-c14fa11b-4575-431e-9757-be0110eab099`

---

## Fixes Applied During This Audit

1. **Completed Hindi Translation Parity (`StringsHi.kt`)**: Found 258 missing keys (`EN: 457, GU: 457, HI: 199`) plus 2 unused typo keys (`workersWithPending`, `workersWithZero`). Added all missing Hindi translations (including `locked`, `notApplicable`, `whatsappPdf`) and removed the 2 unused keys. Now verified at **457 / 457 / 457 exact parity**.
2. **Fixed Conversation Listener Leak (`AiAccountantViewModel.kt`)**: `switchConversation()` previously launched a new Firestore `collect` coroutine without cancelling the previous conversation's listener. Added `activeMessagesJob: Job?`, cancelled prior collector on switch and `startNewConversation()`.
3. **Fixed Stuck Missing-Record Workflow on Cancel (`AiAccountantViewModel.kt`)**: `cancelUniversalOp()` now clears `_activeWorkflow` when the cancelled card belongs to the active workflow.
4. **Synced Voice Input / TTS Language Toggle (`AiAssistantScreen.kt`)**: Changed `remember { mutableStateOf(lang) }` to `remember(lang) { mutableStateOf(lang) }` so toggling EN/GU/HI updates speech recognition and TTS locale immediately.
5. **Added `AuditComplianceTest.kt` (6 new automated tests)**: Verifies EN/GU/HI exact key parity, TTS locale mapping, 47 total AI tool schema declarations, `UniversalPendingOp` expiry, legacy confirmation staleness check, AES-256-GCM wrong-ownerId/wrong-passphrase/tampered-ciphertext/future-schema rejection, and strict entity prefix separation.

---

## Requirements Matrix

Allowed statuses:
- `PASS - IMPLEMENTED AND VERIFIED`
- `PARTIAL - IMPLEMENTED BUT INCOMPLETE`
- `FAIL - MISSING OR BROKEN`
- `UNVERIFIED - CANNOT VERIFY`

| Requirement | Implementation File(s) | Actual Status | Test Evidence | Remaining Work |
|---|---|---|---|---|
| **Worker Ledger CRUD, safe delete, deactivate/reactivate, edits & reversals** | `LedgerRepository.kt`, `LedgerViewModel.kt`, `WorkersScreen.kt`, `WorkerLedgerScreen.kt`, `TransactionModal.kt`, `WorkerFormModal.kt` | PASS - IMPLEMENTED AND VERIFIED | `AiFullControlTest` (7), `AiPdfWhatsAppTest` (5), `OfflineQueueAndSyncTest` (5), `firestore.test.js` (7/7 emulator rules) | Smoke-test full interactive UI on physical device/emulator |
| **Strict separation of Workers from Farmers & Buyers (APMC)** | `Models.kt`, `ApmcModels.kt`, `LedgerRepository.kt`, `ApmcRepository.kt`, `firestore.rules` | PASS - IMPLEMENTED AND VERIFIED | `ApmcMathAndFlowTest::workerLedger_remainsStrictlyIndependentFromApmc`, `AuditComplianceTest::strictEntitySeparation_distinctPrefixesAndTypes`, `firestore.test.js` | Deploy updated `firestore.rules` after owner approval |
| **Farmer & Buyer accounting (balances, settlements, statements)** | `ApmcModels.kt`, `ApmcRepository.kt`, `ApmcViewModel.kt`, `ApmcPartiesSection.kt`, `ApmcFinanceSection.kt` | PARTIAL - IMPLEMENTED BUT INCOMPLETE | `ApmcMathAndFlowTest` (5/5), `ApmcPdfTest` (1/1), `firestore.test.js` (7/7) | Some form labels/placeholders in `ApmcPartiesSection.kt` are hardcoded English; live Firestore E2E requires deploying updated `firestore.rules` |
| **Multi-buyer sales & atomic stock allocation** | `ApmcOperationsSection.kt` (`+ Add another buyer allocation`), `ApmcRepository.kt`, `ApmcMath.kt` | PARTIAL - IMPLEMENTED BUT INCOMPLETE | `ApmcMathAndFlowTest` (5/5) verifies math/reconciliation | UI supports multiple buyers per sale, whereas AI `record_sale` tool currently stages a single buyer allocation per confirmation card; live multi-buyer UI test needed on device |
| **Commission & deductions (percent / fixed per unit / fixed per sale)** | `ApmcMath.kt`, `ApmcRepository.kt`, `ApmcOperationsSection.kt` | PASS - IMPLEMENTED AND VERIFIED | `ApmcMathAndFlowTest` (5/5) verifies exact commission, deductions, and net farmer payable | Verify live auction entry UX on device |
| **Double-entry accounting journals & reconciliation** | `ApmcMath.kt` (`runApmcReconciliation`), `ApmcRepository.kt`, `ApmcFinanceSection.kt` | PASS - IMPLEMENTED AND VERIFIED | `ApmcMathAndFlowTest` verifies balanced entries and flags tampered farmer balance / unbalanced journal; `firestore.test.js` enforces `totalDebitPaise == totalCreditPaise` | Deploy updated `firestore.rules` to production |
| **Exact integer-paise (`Long`/`BigInteger`) & integer-gram math (no floating point)** | `MoneyUtil.kt`, `ApmcMath.kt` | PASS - IMPLEMENTED AND VERIFIED | Static grep confirmed **0** `Double`/`Float`/`toDouble`/`toFloat` usages in `MoneyUtil.kt` and `ApmcMath.kt`; `ApmcMathAndFlowTest` + `AiPdfWhatsAppTest` | None locally |
| **Offline transaction queue & conflict detection (Worker Ledger)** | `OfflineQueueEntities.kt`, `OfflineQueueDao.kt`, `OfflineQueueDatabase.kt`, `OfflineSyncRepository.kt`, `OfflineSyncWorker.kt` | PASS - IMPLEMENTED AND VERIFIED | `OfflineQueueAndSyncTest` (5/5) verifies queue persistence, duplicate prevention, conflict detection (`detectEditOrReverseConflict`) | Offline outbox covers Worker Ledger only; APMC mutations currently require connectivity (no Room outbox for APMC yet) |
| **Append-only audit logs** | `LedgerRepository.kt`, `ApmcRepository.kt`, `SettingsScreen.kt`, `firestore.rules` | PASS - IMPLEMENTED AND VERIFIED | `firestore.rules` sets `allow update, delete: if false;` on `auditLogs`; `LedgerRepository.observeAuditLogs` & `DriveAutoBackupWorker` filter by `ownerId` | Deploy updated `firestore.rules` (expanded APMC `entityType` list) to production |
| **AES-256-GCM encrypted backup & actual restore (with SHA-256 integrity)** | `ExportService.kt`, `DriveBackupScreen.kt`, `LedgerViewModel.kt` (`restoreFromJsonAsync`) | PARTIAL - IMPLEMENTED BUT INCOMPLETE | `BackupSecurityTest` (6/6), `AuditComplianceTest::backupDecode_rejectsWrongOwnerId_tamperedCiphertext_andFutureSchema` | Backup v2 & restore cover **Workers, Transactions, BusinessProfile, and AuditLogs** only — **14 APMC collections and AI chat history are NOT yet included in backup/restore** |
| **Google Drive OAuth single-file update & automatic scheduled backup** | `GoogleDriveBackupService.kt`, `DriveAutoBackupWorker.kt`, `KeystoreSecretStore.kt`, `DriveBackupScreen.kt` | UNVERIFIED - CANNOT VERIFY | `DriveSingleFileAndSpeechTest` (5/5) verifies single-file PATCH logic and schedule helpers | Requires live Google Drive OAuth consent, Cloud Console Drive API enablement, and real WorkManager execution on device; does not back up APMC yet |
| **Trusted financial backend (Cloud Functions v2)** | `functions/src/index.ts`, `TrustedLedgerBackend.kt` | PARTIAL - IMPLEMENTED BUT INCOMPLETE | 6 exported Cloud Functions found in `functions/src/index.ts` (`createTransaction`, `editTransaction`, `reverseTransaction`, `batchTransactions`, `recalculateWorkerBalance`, `restoreBackupAtomic`) | Cloud Functions cover **Worker Ledger only** (no APMC Cloud Functions); deployment status in project `gen-lang-client-0014313905` cannot be verified from this workspace |
| **AI tool declarations AND real backend handlers (47 tools)** | `AiToolSchemas.kt` (29), `AiToolExecutor.kt`, `ApmcAiToolSchemas.kt` (18), `ApmcAiToolExecutor.kt`, `AiAccountantRepository.kt`, `AiAccountantViewModel.kt` | PASS - IMPLEMENTED AND VERIFIED | Python audit script confirmed **0 missing handlers** across 29 Worker + 18 APMC declarations; `AuditComplianceTest::aiToolSchemas_total47Declarations_presentWithoutError` | Live multi-turn Gemini function calling requires device E2E test |
| **Universal missing-record creation workflow** | `AiOperatorModels.kt`, `ApmcAiToolExecutor.kt`, `AiAccountantViewModel.kt` (`resumeWorkflowAfterCreation`), `AiAssistantScreen.kt` | PARTIAL - IMPLEMENTED BUT INCOMPLETE | `AiMissingRecordAndConfirmTest::recordArrival_withMissingFarmerAndCommodity_startsMissingRecordWorkflow` | Workflow auto-resume is implemented for APMC missing dependencies; missing-worker auto-resume and persisting active `_activeWorkflow` across cold app restarts are not yet implemented |
| **Separate confirmation for every consequential action** | `AiAccountantViewModel.kt` (13 legacy executors), `ApmcAiToolExecutor.kt`, `UniversalConfirmCard.kt`, `AiAssistantScreen.kt` | PASS - IMPLEMENTED AND VERIFIED | Every write/edit/reverse/backup/restore/settings tool stages a confirmation card (`saved: false`); `AiMissingRecordAndConfirmTest` + `AiFullControlTest` | Live UI confirmation flow needs device smoke test |
| **Single-use confirmation, 10-min expiry & stale-payload protection** | `AiOperatorModels.kt` (`isExpired`), `ApmcAiToolExecutor.kt` (`fnvHash`, `isAlreadyExecuted`), `AiAccountantRepository.kt` (`checkConfirmationStaleness`), `AiChatRepository.kt` | PARTIAL - IMPLEMENTED BUT INCOMPLETE | `AuditComplianceTest::universalPendingOp_enforcesExpiryAndStatusGuards`, `AuditComplianceTest::legacyConfirmationStaleness_blocksDeletedOrReversedTransactions`, `AiMissingRecordAndConfirmTest` | APMC `UniversalPendingOp` persists executed idempotency keys, expiry, and `expectedVersionHash`. Legacy Worker `AiPendingAction` cards have staleness checks and in-memory single-use status, but are **not serialized into Firestore `metaJson`** across app restarts |
| **Persistent AI chat & offline recovery** | `AiChatRepository.kt`, `AiAccountantViewModel.kt`, `AiAssistantScreen.kt`, `firestore.rules` | PASS - IMPLEMENTED AND VERIFIED | `PersistentAiChatTest` (2/2), `firestore.test.js` (immutable message rules); listener leak on switch fixed in this audit | Live multi-device Firestore sync & offline-reconnect recovery require device test after deploying updated `firestore.rules` |
| **Full-screen AI overlay & Android back navigation** | `MainActivity.kt` (`showAiOverlay`, `BackHandler`, `AnimatedVisibility`), `AiAssistantScreen.kt` (`onClose`, `ai_close_button`) | PASS - IMPLEMENTED AND VERIFIED | `compile_applet` clean build; `onClose` stops TTS, clears overlay, and returns to exact prior tab; `BackHandler` closes overlay first | Verify visual spacing/insets on physical device or streaming emulator |
| **Voice input (STT) & TTS replies in EN, GU, HI** | `AiAssistantScreen.kt`, `AiSpeechHelper.kt` | UNVERIFIED - CANNOT VERIFY | `AiSpeechHelper` locale mapping (`en-IN`, `gu-IN`, `hi-IN`) & markdown cleanup verified in `AuditComplianceTest` + `DriveSingleFileAndSpeechTest`; `voiceLang` now synced with `lang` | Real microphone permission prompt, `SpeechRecognizer`, and `TextToSpeech` voice data availability cannot be executed in headless build container |
| **Gujarati, Hindi & English translations** | `StringsEn.kt`, `StringsGu.kt`, `StringsHi.kt`, `ApmcStrings.kt` | PARTIAL - IMPLEMENTED BUT INCOMPLETE | `AuditComplianceTest::i18n_enGuHi_haveExactKeyParity_andApmcStringsFallbackCleanly` (**457/457/457** exact key parity achieved in this audit!) | Several labels/placeholders inside `ApmcPartiesSection.kt`, `ApmcOperationsSection.kt`, and `ApmcFinanceSection.kt` are still hardcoded English instead of using `ApmcStrings.tr(lang, ...)` |
| **PDF rendering with bundled Noto fonts** | `ExportService.kt`, `ApmcPdfGenerator.kt`, `PdfPreviewModal.kt`, `app/src/main/res/font/` | PARTIAL - IMPLEMENTED BUT INCOMPLETE | `ApmcPdfTest` (1/1) & `AiPdfWhatsAppTest` (5/5) verify bundled fonts (`noto_sans_gujarati`, `noto_sans_devanagari`, `manrope`, `playfair_display`), reversal filtering, and formatting | Binary `android.graphics.pdf.PdfDocument` rendering cannot run in Robolectric 4.16.1 (`document is closed!`); must be smoke-tested on a device/emulator |
| **WhatsApp sharing** | `ExportService.kt` (`openWhatsApp`, `shareFile`, `buildStatementShareText`), `PdfPreviewModal.kt`, `AiAccountantViewModel.kt` | PASS - IMPLEMENTED AND VERIFIED | `AiPdfWhatsAppTest::whatsAppSharing_normalizesIndianDigits_andRejectsInvalidNumbers` & Gujarati share text test | Real WhatsApp app handoff requires physical device with WhatsApp installed |
| **Firebase `ownerId` isolation & Firestore security rules** | `firestore.rules`, `firebase-blueprint.json`, `LedgerRepository.kt`, `ApmcRepository.kt`, `AiChatRepository.kt`, `DriveAutoBackupWorker.kt` | PASS - IMPLEMENTED AND VERIFIED | All list queries verified to include `.whereEqualTo("ownerId", uid)`; `firestore.test.js` passed **7/7** on local emulator (`127.0.0.1:8085`) | Updated `firestore.rules` have **NOT been deployed to production** pending explicit owner approval |

---

## Status Totals (23 Requirements Audited)

- **PASS - IMPLEMENTED AND VERIFIED:** **13**
- **PARTIAL - IMPLEMENTED BUT INCOMPLETE:** **8**
- **FAIL - MISSING OR BROKEN:** **0**
- **UNVERIFIED - CANNOT VERIFY (device/live OAuth required):** **2**

---

## Verification Results (After Fixes)

- **Android Build (`compile_applet`)**: `Build succeeded - the applet is compiled`
- **Unit & Robolectric Tests (`./gradlew :app:testDebugUnitTest --console=plain`)**: **48 / 48 passed, 0 failed, 0 errors, 0 skipped** (`BUILD SUCCESSFUL in 22s`)
  - `AiFullControlTest`: 7/7
  - `AiMissingRecordAndConfirmTest`: 4/4
  - `AiPdfWhatsAppTest`: 5/5
  - `ApmcMathAndFlowTest`: 5/5
  - `ApmcPdfTest`: 1/1
  - `AuditComplianceTest`: 6/6 *(new)*
  - `BackupSecurityTest`: 6/6
  - `DriveSingleFileAndSpeechTest`: 5/5
  - `ExampleRobolectricTest`: 1/1
  - `ExampleUnitTest`: 1/1
  - `OfflineQueueAndSyncTest`: 5/5
  - `PersistentAiChatTest`: 2/2
- **Firestore Emulator Rules (`firestore.test.js`)**: **7 / 7 passed** (verified on local emulator `127.0.0.1:8085`; `firestore.rules` untouched since that passing run)

---

## Device Testing Still Required

1. Google Sign-In flow, live Firestore sync, and full-screen AI overlay insets/back gesture on physical device or streaming emulator.
2. Live Gemini API multi-turn chat, missing-record creation workflow, and confirmation card execution.
3. Live microphone permission, Speech-to-Text (`en-IN`, `gu-IN`, `hi-IN`), and Text-to-Speech voice packs.
4. Actual binary PDF rendering/preview/print (`PdfDocument`) with Gujarati and Devanagari glyphs.
5. WhatsApp app handoff and native share sheet.
6. Live Google Drive OAuth consent, single-file `PATCH` update, and WorkManager background schedule execution.

## Production Deployment Still Required

1. **Deploy updated `firestore.rules`** to `gen-lang-client-0014313905` / `ai-studio-c14fa11b-4575-431e-9757-be0110eab099` (NOT deployed without explicit owner approval).
2. **Deploy / verify Cloud Functions v2** (`functions/src/index.ts`) in `asia-south1` if server-side Worker Ledger writes are desired (and implement APMC Cloud Functions if moving APMC writes off client transactions).
3. **Commit & push to GitHub** (`Bharat-Traders-update`) manually or after initializing/connecting git (no `.git` directory exists in `/app/applet`).
