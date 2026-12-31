# Requirements Compliance Audit — Bharat Traders Hisab

**Date:** 2026-12-30  
**Project:** `com.aistudio.bharattraders.hisabq` (namespace `com.example`)  
**Firebase Project ID:** `gen-lang-client-0014313905` | **Database ID:** `ai-studio-c14fa11b-4575-431e-9757-be0110eab099`

## Summary After Gap-Closure Phases 1–10

- **JVM / Robolectric Tests:** **56 / 56 passed** (0 failures, 0 skipped) across 13 test suites.
- **Firestore Emulator Security Tests:** **7 / 7 passed** (`firestore.test.js` on `127.0.0.1:8085`).
- **Localization Key Parity:** **457 / 457 / 457** (`StringsEn` / `StringsGu` / `StringsHi`) + **170 / 170 / 170** (`ApmcStrings` EN / GU / HI) with exact placeholder token parity.
- **AI Tool Coverage:** **47 declared tools** (29 Worker/Core + 18 APMC) with matching handlers.
- **Compilation:** `compile_applet` **BUILD SUCCESSFUL**.
- **Cloud / Device Verification:** Live Cloud Functions deployment, live Google Drive OAuth, live TTS/STT hardware audio, and native PDF rendering on real Android devices remain **UNVERIFIED** (no ADB/device/live deployment performed).

## Requirement Compliance Matrix

| Requirement | Implementation File(s) | Status | Test Evidence | Remaining Gap / Note |
|---|---|---|---|---|
| Worker Ledger & strict separation from APMC | `Models.kt`, `LedgerRepository.kt`, `ApmcRepository.kt`, `ApmcPartiesSection.kt` | COMPLETE | `AuditComplianceTest.strictEntitySeparation_distinctPrefixesAndTypes` | None |
| Farmer & Buyer accounting | `ApmcRepository.kt`, `ApmcPartiesSection.kt`, `ApmcMath.kt` | COMPLETE | `ApmcMathAndFlowTest` (5/5) | On-device visual review UNVERIFIED |
| Multi-buyer sales & stock allocation (UI + AI) | `ApmcOperationsSection.kt`, `ApmcAiToolSchemas.kt`, `ApmcAiToolExecutor.kt` | COMPLETE | `PhaseGapClosureTest.phase3_multiBuyerAiRecordSale_stagesSingleOp_blocksOversellAndMissingRate` | Live Firestore read-back verification on device UNVERIFIED |
| Commission & deductions (effective-dated) | `ApmcMath.kt`, `ApmcOperationsSection.kt` | COMPLETE | `ApmcMathAndFlowTest`, `PhaseGapClosureTest` | None |
| Double-entry accounting & reconciliation | `ApmcMath.kt`, `ApmcFinanceSection.kt`, `ApmcBackupCodec.kt` | COMPLETE | `ApmcMathAndFlowTest`, `PhaseGapClosureTest.phase1_restorePreview_blocksUnbalancedJournalAndInvalidTransactionAmount` | None |
| Exact integer-paise & gram calculations | `MoneyUtil.kt`, `ApmcMath.kt` | COMPLETE | `OfflineQueueAndSyncTest.concurrentTransactions_preserveExactPaiseBalanceInvariant`, `PhaseGapClosureTest` | No floating-point math in money/weight helpers |
| Offline transaction queue (Worker + APMC) & conflict detection | `OfflineQueueDatabase.kt` (v2 + `MIGRATION_1_2`), `OfflineQueueDao.kt`, `ApmcOfflineSyncRepository.kt`, `OfflineSyncWorker.kt`, `ApmcViewModel.kt`, `ApmcHubScreen.kt` | COMPLETE | `OfflineQueueAndSyncTest` (5/5), `PhaseGapClosureTest.phase2_apmcOfflineQueue_idempotencyFifoAndConflictDetection` | End-to-end airplane-mode device sync UNVERIFIED |
| Cloud Functions v2 APMC endpoints | `functions/src/index.ts`, `TrustedLedgerBackend.kt` | CODE COMPLETE (UNDEPLOYED) | Static inspection; 7 APMC callables wired | `functions/node_modules` absent in container; `tsc` & live deploy NOT run |
| Append-only audit logs | `LedgerRepository.kt`, `firestore.rules` | COMPLETE | `firestore.test.js` test #7 | None |
| AES-256-GCM backup & actual restore (Worker + 14 APMC collections, schema v3) | `ExportService.kt`, `ApmcBackupCodec.kt`, `ApmcRepository.kt`, `DriveAutoBackupWorker.kt`, `LedgerViewModel.kt`, `DriveBackupScreen.kt` | COMPLETE | `BackupSecurityTest` (6/6), `PhaseGapClosureTest.phase1_*` | Restore executes as two-step (Worker + APMC); live Drive upload UNVERIFIED |
| Google Drive OAuth & single-file PATCH auto-backup | `GoogleDriveBackupService.kt`, `DriveAutoBackupWorker.kt`, `DriveBackupScreen.kt` | COMPLETE | `DriveSingleFileAndSpeechTest` (5/5) | Live Google OAuth consent & Drive PATCH on device UNVERIFIED |
| Universal missing-record workflow (Workers + APMC masters) | `PendingWorkflowCodec.kt`, `AiToolExecutor.kt`, `ApmcAiToolExecutor.kt`, `AiAccountantViewModel.kt` | COMPLETE | `AiMissingRecordAndConfirmTest` (4/4), `PhaseGapClosureTest.phase4_*` | Separate confirmation card for master creation & resumed financial op |
| Persistent confirmation cards (ALL 13 legacy + Universal ops) | `PendingActionCodec.kt`, `AiChatRepository.kt`, `AiAccountantViewModel.kt`, `UniversalConfirmCard.kt` | COMPLETE | `PhaseGapClosureTest.phase5_pendingActionCodec_roundTripsAll13Subtypes_andEnforcesGuards`, `AuditComplianceTest` | Single-use, replay, ownerId, 10-min TTL & staleness enforced |
| Persistent AI chat & offline recovery | `AiChatRepository.kt`, `AiAccountantViewModel.kt` | COMPLETE | `PersistentAiChatTest` (2/2) | None |
| Full-screen AI overlay & Android back navigation | `AiAssistantScreen.kt`, `MainActivity.kt` | COMPLETE | Visual/code inspection + back handler | On-device gesture back test UNVERIFIED |
| Voice input & TTS in EN/GU/HI | `AiAssistantScreen.kt`, `AiSpeechHelper.kt` | COMPLETE | `DriveSingleFileAndSpeechTest`, `AuditComplianceTest` | Live mic/TTS audio on real device UNVERIFIED |
| Gujarati, Hindi & English translations | `StringsEn.kt`, `StringsGu.kt`, `StringsHi.kt`, `ApmcStrings.kt`, `Apmc*Section.kt`, `UniversalConfirmCard.kt` | COMPLETE | `PhaseGapClosureTest.phase6_apmcAndCoreStrings_haveExactEnGuHiParity` | 457/457/457 core + 170/170/170 APMC parity |
| PDF rendering with bundled Noto fonts | `ExportService.kt`, `ApmcPdfGenerator.kt` | COMPLETE | `ApmcPdfTest` (1/1), `AiPdfWhatsAppTest` (5/5) | Native `PdfDocument` visual glyph check on device UNVERIFIED |
| WhatsApp sharing | `ExportService.kt`, `AiToolExecutor.kt` | COMPLETE | `AiPdfWhatsAppTest` (5/5) | Live WhatsApp handoff on device UNVERIFIED |
| Firebase `ownerId` isolation & security rules | `firestore.rules`, `firestore.test.js` | COMPLETE | `firestore.test.js` (7/7 passed on emulator) | Rules NOT deployed to production |
