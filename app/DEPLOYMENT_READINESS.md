# Deployment Readiness — Bharat Traders Hisab

**Date:** 2026-12-30  
**Safety Confirmation:** **NO** Firestore rules deployed, **NO** Cloud Functions deployed, **NO** GitHub pushes made, **NO** production data modified/deleted, **NO** Firebase config or auth settings changed.

## Verified Firebase Target Configuration

| Property | Value | Source |
|---|---|---|
| Firebase `project_id` | `gen-lang-client-0014313905` | `app/google-services.json` |
| Firebase `project_number` | `326544669310` | `app/google-services.json` |
| `firestore_database_id` | `ai-studio-c14fa11b-4575-431e-9757-be0110eab099` | `app/src/main/res/values/firebase_applet_config.xml` & `firebase.json` |
| Cloud Functions region | `asia-south1` | `functions/src/index.ts` & `TrustedLedgerBackend.kt` |
| App `applicationId` | `com.aistudio.bharattraders.hisabq` | `app/build.gradle.kts` |

*(No discrepancy detected between `google-services.json`, `firebase_applet_config.xml`, and `firebase.json`.)*

## Readiness Checks

| Check | Status | Notes |
|---|---|---|
| Android debug compilation (`compile_applet`) | PASS | `BUILD SUCCESSFUL` |
| JVM / Robolectric suite (`:app:testDebugUnitTest`) | PASS | **56 / 56 passed** (0 failures, 0 skipped) |
| Firestore rules emulator tests (`firestore.test.js`) | PASS | **7 / 7 passed** on `127.0.0.1:8085` |
| EN / GU / HI key & placeholder parity | PASS | Core 457/457/457 + APMC 170/170/170 |
| Cloud Functions TypeScript compile (`tsc --noEmit`) | UNVERIFIED | `functions/node_modules` not installed in container |
| Cloud Functions v2 deployment | NOT DEPLOYED | 7 APMC endpoints + v3 backup callable ready in `functions/src/index.ts` |
| Firestore security rules deployment | NOT DEPLOYED | Local rules verified on emulator; deploy manually after review |
| Physical Android device checklist (22 items) | UNVERIFIED | See `/DEVICE_TESTING_GUIDE.md` |

## Known Architectural Notes (Pre-Deploy Review)

1. **Two-step restore in `LedgerViewModel.restoreFromJsonAsync`:** Restores Worker Ledger via `trustedBackend.restoreBackupAtomic` (accepts v3) and APMC collections separately via `onRestoreApmc`. Safe and non-overwriting, with a pre-restore safety snapshot saved locally first. If single-call atomic server restore is desired later, switch to `restoreFullBackupAtomic`.
2. **Chunked batch writes in `functions/src/index.ts` (`restoreFullBackupAtomic`):** Uses chunked 400-operation Firestore batches (not a single cross-collection transaction) and reads target document existence in a loop via `ref.get()` to skip existing IDs. For very large restores (>2,000 docs), consider batching existence checks via `db.getAll(...)`.
3. **App Check enforcement:** All Cloud Functions v2 callables specify `enforceAppCheck: true`. Ensure Play Integrity / App Check provider is configured and registered in Firebase Console before enabling production callable traffic.

## Manual Pre-Release Steps (Operator Action Required)

1. Run `npm ci && npm run build` inside `functions/` to verify TypeScript compilation cleanly.
2. Deploy Firestore rules explicitly targeting database `ai-studio-c14fa11b-4575-431e-9757-be0110eab099`.
3. Deploy Cloud Functions v2 to `asia-south1` and verify App Check tokens on a test build.
4. Execute all 22 scenarios in `/DEVICE_TESTING_GUIDE.md` on a physical Android device.
