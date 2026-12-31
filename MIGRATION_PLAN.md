# Migration Plan — Bharat Traders (`SOURCE` → `TARGET`)

## Repositories & Target Environment

| Role | Identifier / Location | Commit / Baseline |
|---|---|---|
| **SOURCE (Reference)** | `https://github.com/lisanbhoraniya486/Bharat-Traders.git` (React/TS/Vite/Capacitor web app) | `main` @ `42129c98ae7e0426ec1d12d313cad6c838634742` |
| **TARGET (Active App)** | `https://github.com/lisanbhoraniya486/Bharat-Traders-update.git` (Native Android Kotlin + Jetpack Compose at `/app/applet`) | `main` @ `d04fb05d58dfe2a7b97fce3e036d1e17d547deef` |
| **Shared Firebase Project** | `gen-lang-client-0014313905` (`project_number: 326544669310`) | Preserved (no config replaced) |
| **Shared Firestore Database** | `ai-studio-c14fa11b-4575-431e-9757-be0110eab099` | Backward-compatible schema |
| **Workspace Git Status** | `/app/applet` contains no `.git` directory | No branch/commit/push performed |

## Migration Principles

1. **Additive & Backward-Compatible**: Preserve all existing Worker Ledger, Offline Queue, Google Drive Encrypted Backup (Manual + Single-File Auto-Sync), WhatsApp sharing, trilingual EN/GU/HI UI, light/dark themes, and heritage forest-green (`#0F3D2E`) / antique-brass (`#D4AF37`) design identity.
2. **Strict Entity Separation**: Workers, Farmers, and Buyers remain separate Firestore collections, models, repositories, and UI modules.
3. **Exact Integer Accounting**: Money stored in integer paise (`Long` / `BigInteger` intermediate math to prevent overflow); weights stored in integer grams (`Long`).
4. **No Unrestricted AI Writes**: Every data-mutating AI action produces a single-use `UniversalPendingOp` with `operationId`, `idempotencyKey`, 10-minute TTL, and FNV `expectedVersionHash` staleness guard requiring explicit user confirmation.
5. **Local-Only Rules Testing**: Updated `firestore.rules` validated on local Firestore Emulator (`127.0.0.1:8085`) and **not deployed to production** pending owner approval.

## Feature Mapping (`SOURCE` → `TARGET`)

| Module | SOURCE Capability | TARGET Android Implementation | Status |
|---|---|---|---|
| **APMC Master Data** | Farmers, Buyers, Commodities, Cash/Bank Accounts | `ApmcModels.kt`, `ApmcRepository.kt`, `ApmcPartiesSection.kt`, `ApmcHubScreen.kt` | COMPLETED AND TESTED |
| **APMC Operations** | Arrivals, Multi-buyer Sales, Allocations, Commission/Deductions | `ApmcMath.kt`, `ApmcRepository.kt`, `ApmcOperationsSection.kt` | COMPLETED AND TESTED |
| **APMC Finance & Journals** | Farmer Payments, Buyer Payments, Expenses, Double-Entry Journals, Reversals, Reconciliation | `ApmcRepository.kt`, `ApmcFinanceSection.kt`, `ApmcMath.runApmcReconciliation` | COMPLETED AND TESTED |
| **APMC PDF Statements** | Farmer & Buyer A4 statements with Gujarati/Hindi/English fonts | `ApmcPdfGenerator.kt` (content builders unit-tested; on-device `PdfDocument` rendering requires emulator/device smoke test) | IMPLEMENTED BUT NOT FULLY TESTED |
| **Universal Missing-Record Workflow** | Detect missing farmer/buyer/worker/commodity/account/arrival, collect details, confirm creation, verify ID, auto-resume original task | `AiOperatorModels.kt`, `ApmcAiToolExecutor.kt`, `AiAccountantViewModel.kt`, `AiAssistantScreen.kt` | IMPLEMENTED BUT NOT FULLY TESTED |
| **Universal Confirmation & Staleness Guard** | Single-use `operationId`, `idempotencyKey`, 10-min TTL, FNV `expectedVersionHash`, direct typed confirm/cancel bypass | `AiOperatorModels.kt`, `GujaratiAccountingParser.kt`, `UniversalConfirmCard.kt` | COMPLETED AND TESTED |
| **Persistent AI Chat** | `users/{uid}/aiConversations/{convId}/messages/{msgId}`, local cache, offline queue, dedup, switching, pending-op recovery | `AiChatRepository.kt`, `AiAccountantViewModel.kt`, `AiAssistantScreen.kt` | COMPLETED AND TESTED |
| **Firestore Security Rules** | Backward-compatible Worker rules + 14 APMC collections + immutable AI chat messages + expanded audit log types | `firestore.rules`, `firebase-blueprint.json`, `firestore.test.js` | COMPLETED AND TESTED (Emulator Only — Not Deployed) |
| **Live Production Deployment & Git Push** | Deploy rules / push to `Bharat-Traders-update` | Held back by safety policy pending explicit owner approval | REQUIRES MANUAL CONFIGURATION |

## Security & Rollout Plan

1. **Before Deploying Rules**: Owner reviews `firestore.rules` diff and confirms deployment to `ai-studio-c14fa11b-4575-431e-9757-be0110eab099`.
2. **No Data Migration Required**: All new APMC and AI chat collections are additive under `users/{uid}/...` with `ownerId == request.auth.uid` filtering. Existing Worker Ledger documents continue to work unchanged.
3. **Rollback**: Revert `firestore.rules` to the previous deployed version if any regression occurs; Android UI cleanly hides empty APMC collections without affecting Workers.
