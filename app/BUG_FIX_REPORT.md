# Bug Fix Report — Bharat Traders Hisab

**Date:** 2026-12-30

## Bugs Fixed in This Session

1. **Syntax error in `ApmcOfflineSyncRepository.kt:182`**
   - Missing closing parenthesis on `put("idempotencyKey", key)` inside `enqueueBuyerPayment`.
   - **Fix:** Closed the call properly.

2. **Type-inference compiler error in `ApmcAiToolExecutor.kt:404 & 412`**
   - `buildMap { o.keys().forEach { ... } }` inside `mapNotNull` failed Kotlin type inference for `K`/`V` when parsing JSON string `allocations`.
   - **Fix:** Specified explicit `buildMap<String, Any?>` with a standard `Iterator` `while (iter.hasNext())` loop.

3. **Argument type mismatch in `AiAccountantViewModel.kt:818`**
   - Passed `apmcSnap` (`ApmcBackupSnapshot`) instead of `apmcSnap.collectionCounts()` (`Map<String, Int>`) to `ExportService.encryptAesGcmV3`.
   - **Fix:** Passed `apmcSnap.collectionCounts()`.

4. **Unresolved `SyncFlushReport` field names in `ApmcViewModel.kt:189–196`**
   - Referenced `rep.synced`, `rep.conflicts`, and `rep.failed` instead of `rep.syncedCount`, `rep.conflictCount`, and `rep.failedCount`.
   - **Fix:** Updated all references to match `SyncFlushReport`.

5. **Unnecessary safe-call warnings in `AiAssistantScreen.kt:171–172`**
   - `engine?.stop()` and `engine?.shutdown()` called safe-call on non-null `TextToSpeech` inside `onDispose`.
   - **Fix:** Changed to `engine.stop()` and `engine.shutdown()`.

6. **Incomplete APMC localization & hardcoded dialog labels**
   - `ApmcHubScreen.kt`, `UniversalConfirmCard.kt`, `ApmcPartiesSection.kt`, `ApmcOperationsSection.kt`, `ApmcFinanceSection.kt`, and `ApmcComponents.kt` contained hardcoded English strings and referenced new `ApmcStrings` keys not yet defined.
   - **Fix:** Added all missing keys to `ApmcStrings.kt` (170 keys each in EN, GU, HI with exact placeholder parity) and wired all UI components to `ApmcStrings.tr(lang, ...)`.

7. **Test alignment with schema v3 & tool executor contracts**
   - `BackupSecurityTest.kt` and `AuditComplianceTest.kt` asserted `schemaVersion == 2` even though `buildBackupJsonV2`/`encryptAesGcmV2` intentionally delegate to v3 so no caller creates an APMC-less backup.
   - `PhaseGapClosureTest.kt` aligned `STAGED_FOR_CONFIRMATION`, `workerId`, `proposedValues` assertions, and zero-count omitted map lookup.

## Previously Resolved Critical Issues (Preserved)

- `PERMISSION_DENIED` on Firestore list queries fixed by filtering `.whereEqualTo("ownerId", uid)` and sorting in Kotlin.
- `@DocumentId` deserialization crash removed across models (using `doc.id` fallback).
- Gemini tool declaration empty-enum error prevented.
- Full-screen AI overlay close button and top-layer z-ordering preserved.
- Single-file Google Drive backup `PATCH` semantics preserved.
