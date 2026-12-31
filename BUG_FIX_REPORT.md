# Bug Fix Report — Bharat Traders Hisab

## Earlier Session Baseline Fixes (Carried Forward & Preserved)

1. **`PERMISSION_DENIED` on Shared Named Firestore Database**:
   - *Cause*: Queries lacked `ownerId` filters required by shared Firestore rules, and `firebase.json` did not target the named database `ai-studio-c14fa11b-4575-431e-9757-be0110eab099`.
   - *Fix*: Added `ownerId` filters on queries, aligned `firestore.rules`, and updated `firebase.json` database ID.
2. **`@DocumentId` Runtime Deserialization Crash**:
   - *Cause*: Firestore documents already contained an `id` field, causing `RuntimeException: cannot apply @DocumentId on this property for class com.example.data.model.Worker`.
   - *Fix*: Removed `@DocumentId` annotations in `Models.kt` and applied `doc.id` fallback mapping.
3. **Gemini AI Timeout & Empty Enum Schema Error**:
   - *Cause*: `paymentMethod.enum[0]: cannot be empty` rejected requests in Gemini schema validation; high default thinking budgets caused timeouts on Gujarati queries.
   - *Fix*: Removed empty enum entries, configured `ThinkingLevel.LOW` for `gemini-4-hydrogen` (25s) and `ThinkingLevel.MINIMAL` for `gemini-3.5-flash-lite` (35s) with transient-only failover.
4. **Auto-Backup Switch Contrast**:
   - *Fix*: Updated Material 3 switch color contrast on Settings screen.

## Migration & Verification Bug Fixes

5. **`ApmcViewModel` Constructor Mismatch (`MainActivity.kt`)**:
   - *Cause*: `MainActivity.kt` called `ApmcViewModel(uid, repository)` without required `appContext: Context`.
   - *Fix*: Passed `ApmcViewModel(uid = user.uid, repo = ApmcRepository(appContext), appContext = appContext)`.
6. **`FunctionDeclaration.name` Internal Visibility (`ApmcAiToolSchemas.kt`)**:
   - *Cause*: Firebase AI SDK declares `FunctionDeclaration.name` as `internal`, preventing runtime set derivation.
   - *Fix*: Defined an explicit `val toolNames: Set<String>` listing all 18 APMC tool names (verified by `apmcToolSchemas_allDeclared_andNoEmptyEnums`).
7. **`ApmcReasonDialog` Missing `onDismiss` (`ApmcFinanceSection.kt`)**:
   - *Cause*: Three reversal dialogs omitted required `onDismiss` parameter.
   - *Fix*: Passed `onDismiss = { reversing = null }` on all 3 invocations.
8. **Firestore Rules vs `ApmcRepository` Audit Log Parity (`firestore.rules`)**:
   - *Cause*: `ApmcRepository.auditMap` writes APMC `entityType`s (`farmer`, `buyer`, `commodity`, `cash_bank_account`, `arrival`, `sale`, `farmer_payment`, `buyer_payment`, `expense`), `action` up to 80 chars, and `summary` up to 400 chars, which stricter legacy rules rejected.
   - *Fix*: Expanded `isValidAuditLog` in `firestore.rules` (verified by emulator test suite).
9. **Reversed `sale_allocations` Outstanding Balance Invariant (`firestore.rules`)**:
   - *Cause*: `ApmcRepository.reverseSale` sets `sale_allocations.outstandingPaise = 0` when `status == 'reversed'`, which would fail `outstandingPaise == grossAmountPaise - collectedPaise`.
   - *Fix*: Updated `isValidSaleAllocation` to enforce `status == 'reversed' ? data.outstandingPaise == 0 : data.outstandingPaise == (data.grossAmountPaise - data.collectedPaise)` (verified by emulator test suite).
10. **Unit Test Helper Name Mismatch (`ApmcMathAndFlowTest.kt:168`)**:
    - *Cause*: Test called nonexistent `MoneyUtil.computeWorkerBalance(...)`.
    - *Fix*: Updated to call the real helper `MoneyUtil.computeOutstandingPaise(...)`.
11. **`org.json.JSONObject not mocked` in `AiMissingRecordAndConfirmTest.kt`**:
    - *Cause*: Plain JUnit test invoked `ApmcAiToolExecutor`, which uses Android's `org.json.JSONObject` (stubbed outside Robolectric).
    - *Fix*: Annotated `AiMissingRecordAndConfirmTest` with `@RunWith(RobolectricTestRunner::class)` and `@Config(sdk = [36])`.
12. **Testable APMC PDF Content Builders (`ApmcPdfGenerator.kt` & `ApmcPdfTest.kt`)**:
    - *Cause*: Robolectric 4.16.1 does not implement native `android.graphics.pdf.PdfDocument` creation (`document is closed!` even under `@GraphicsMode(NATIVE)`).
    - *Fix*: Extracted `buildFarmerStatementContent` and `buildBuyerStatementContent` inside `ApmcPdfGenerator.kt` (reused directly by `generateFarmerStatementPdf` and `generateBuyerStatementPdf`) so row formatting, reversal filtering, Gujarati text preservation, totals, and bundled font loading are covered by unit tests while preserving the full native Android `PdfDocument` generator.
