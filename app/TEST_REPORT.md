# Test Report — Bharat Traders Hisab

**Date:** 2026-12-30  
**Environment:** Cloud Linux build container (no Android device/emulator or ADB)

## 1. Android Compilation

- **Command:** `compile_applet`
- **Result:** **BUILD SUCCESSFUL**

## 2. Local JVM / Robolectric Unit Tests (`@Config(sdk = [36])`)

- **Command:** `./gradlew :app:testDebugUnitTest --console=plain`
- **Result:** **56 / 56 passed** (0 failures, 0 skipped, 0 errors)

| Test Suite | Tests | Passed | Failed |
|---|---:|---:|---:|
| `AiFullControlTest` | 7 | 7 | 0 |
| `AiMissingRecordAndConfirmTest` | 4 | 4 | 0 |
| `AiPdfWhatsAppTest` | 5 | 5 | 0 |
| `ApmcMathAndFlowTest` | 5 | 5 | 0 |
| `ApmcPdfTest` | 1 | 1 | 0 |
| `AuditComplianceTest` | 6 | 6 | 0 |
| `BackupSecurityTest` | 6 | 6 | 0 |
| `DriveSingleFileAndSpeechTest` | 5 | 5 | 0 |
| `ExampleRobolectricTest` | 1 | 1 | 0 |
| `ExampleUnitTest` | 1 | 1 | 0 |
| `OfflineQueueAndSyncTest` | 5 | 5 | 0 |
| `PersistentAiChatTest` | 2 | 2 | 0 |
| `PhaseGapClosureTest` *(new)* | 8 | 8 | 0 |
| **Total** | **56** | **56** | **0** |

### New Coverage in `PhaseGapClosureTest`
- Schema v3 AES-256-GCM round-trip for all 14 APMC collections + wrong-`ownerId`/wrong-passphrase/tampered ciphertext rejection.
- Pre-restore preview diff (new vs skipped counts), unbalanced journal rejection, and non-positive transaction rejection.
- Room `OfflineQueueDatabase` v2 `offline_apmc_queue` idempotency dedup, FIFO ordering, and `detectReversalConflict` (deleted, already reversed, stale timestamp, clean).
- Multi-buyer AI `record_sale` (2 buyers staged in ONE `UniversalPendingOp` with exact integer-paise totals ₹7,300.00 / ₹146.00 / ₹7,154.00, missing rate blocked, stock oversell blocked, missing 2nd buyer triggers `MISSING_DEPENDENCY` preserving full `allocations` array).
- `PendingWorkflowCodec` round-trip and nested array slot patching (`allocations[1].buyerNameOrId`, `items[0].workerId`).
- Worker `AiToolExecutor.handleAddTransaction` emitting `MISSING_DEPENDENCY` with `WorkflowDependencyKind.WORKER` for unknown worker.
- `PendingActionCodec` round-trip for all 13 `AiPendingAction` subtypes + `validateBeforeExecute` (single-use, owner mismatch, 10-min expiry, replay block).
- Exact 100% key and placeholder parity across `ApmcStrings` (170/170/170 EN/GU/HI) and `StringsEn`/`StringsGu`/`StringsHi` (457/457/457).

## 3. Firestore Security Rules Emulator Tests

- **Command:** `firebase emulators:exec --only firestore --project demo-no-project 'FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js'`
- **Result:** **7 / 7 passed** (0 failures, 0 skipped)
- `firestore-debug.log` removed immediately after run.

## 4. Not Run / Out of Scope in This Container

- **Cloud Functions TypeScript check (`tsc --noEmit`):** Not run because `functions/node_modules` is not installed in the container (no `npm install` executed to avoid modifying environment).
- **Android Instrumented / Espresso / On-Device Tests:** Not run (no emulator/ADB available). See `/DEVICE_TESTING_GUIDE.md` for all 22 manual verification scenarios.
- **Production Deployment Tests (Firebase Rules / Functions / Live Drive OAuth / Live Gemini API):** Not run (no deployment performed).
