# Test Report — Bharat Traders Hisab

## Test Execution Summary

| Suite / Tool | Command | Result | Details |
|---|---|---|---|
| **Android Build (`compile_applet`)** | `compile_applet` | **PASS** | `Build succeeded - the applet is compiled` |
| **JVM & Robolectric Unit Tests** | `./gradlew :app:testDebugUnitTest --console=plain` | **PASS** | **42 tests run, 42 passed, 0 failed, 0 skipped** (`BUILD SUCCESSFUL in 24s`) |
| **Firestore Security Rules (Local Emulator)** | `firebase emulators:exec --only firestore --project demo-no-project 'FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js'` | **PASS** | **7 tests run, 7 passed, 0 failed** (earlier run this migration; rules unchanged since) |

## Breakdown of `./gradlew :app:testDebugUnitTest` (42 / 42 Passed)

| Test Class | Tests | Failures | Errors | Skipped | Time (s) |
|---|---:|---:|---:|---:|---:|
| `com.example.AiFullControlTest` | 7 | 0 | 0 | 0 | 0.726 |
| `com.example.AiMissingRecordAndConfirmTest` | 4 | 0 | 0 | 0 | 0.241 |
| `com.example.AiPdfWhatsAppTest` | 5 | 0 | 0 | 0 | 0.323 |
| `com.example.ApmcMathAndFlowTest` | 5 | 0 | 0 | 0 | 0.036 |
| `com.example.ApmcPdfTest` | 1 | 0 | 0 | 0 | 8.865 |
| `com.example.BackupSecurityTest` | 6 | 0 | 0 | 0 | 2.639 |
| `com.example.DriveSingleFileAndSpeechTest` | 5 | 0 | 0 | 0 | 0.529 |
| `com.example.ExampleRobolectricTest` | 1 | 0 | 0 | 0 | 0.058 |
| `com.example.ExampleUnitTest` | 1 | 0 | 0 | 0 | 0.001 |
| `com.example.OfflineQueueAndSyncTest` | 5 | 0 | 0 | 0 | 1.376 |
| `com.example.PersistentAiChatTest` | 2 | 0 | 0 | 0 | 0.100 |
| **Total** | **42** | **0** | **0** | **0** | **—** |

## Firestore Security Rules Emulator Coverage (7 / 7 Passed)

Tested locally against database `ai-studio-c14fa11b-4575-431e-9757-be0110eab099` on `127.0.0.1:8085`:
- Unauthenticated access denied.
- Cross-tenant read/write denied (`ownerId` isolation).
- Business profile & Worker CRUD rules preserved.
- Ledger transaction validation rules preserved.
- APMC collections (14 collections): integer-paise/gram validation, reversed `sale_allocations` invariant (`outstandingPaise == 0`), balanced double-entry journals, expanded `auditLogs` entity types/lengths.
- Immutable AI chat messages under `users/{uid}/aiConversations/{convId}/messages/{msgId}`.
- Worker deletion & backup history rules preserved.

## Known Environment Limitations & Manual Verification Still Required

1. **No Production Rules Deployment**: Updated `firestore.rules` were tested **only** on the local emulator and have **NOT** been deployed to production project `gen-lang-client-0014313905` pending explicit owner approval.
2. **No Git Push**: `/app/applet` has no `.git` directory; no branch, commit, or push to `https://github.com/lisanbhoraniya486/Bharat-Traders-update.git` was performed.
3. **No Emulator/ADB in Build Container**: Instrumented UI tests (Espresso) and `adb` commands cannot run in this environment. The following require manual verification in the streaming emulator or on a physical Android device:
   - End-to-end Google Sign-In & live Firestore read/write against the shared DB once updated rules are approved/deployed.
   - Live Gemini API multi-turn missing-record workflow + confirmation card UI + TTS voice output.
   - Binary PDF rendering output (`PdfDocument`) for Farmer/Buyer APMC statements (Robolectric 4.16.1 does not shadow native `PdfDocument` creation).
   - Manual & Automatic Google Drive OAuth single-file encrypted backup upload and restore.
