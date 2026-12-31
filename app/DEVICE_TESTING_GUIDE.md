# Android Device Testing Guide — Bharat Traders Hisab

All 22 physical-device scenarios below are currently **UNVERIFIED** on real hardware (this cloud build environment has no Android emulator or ADB). Run each test on an Android device signed in with Google Sign-In before production release.

| # | Scenario | Status | Exact Verification Steps | Expected Result |
|---:|---|---|---|---|
| 1 | Google Sign-In & Auth Gate | UNVERIFIED | Fresh install, tap Sign in with Google, complete consent. | App lands on Home dashboard; no `PERMISSION_DENIED` banner appears. |
| 2 | Worker Ledger Creation & Separation | UNVERIFIED | Create Worker `Ramesh (Morbi)` (`BT-0001`), open APMC Farmers list. | Worker appears only in Workers; Farmers list remains separate (`FRM-` prefix). |
| 3 | Worker Credit/Debit/Payment Exact Math | UNVERIFIED | Post ₹1,000.50 credit, ₹200.25 debit, ₹300.00 payment. | Balance displays exact `₹500.25`; Audit Log records each entry. |
| 4 | APMC Farmer & Buyer Master Creation | UNVERIFIED | Open APMC Hub -> Farmers & Buyers; create one Farmer and two Buyers. | Records persist across force-close & reopen with `FRM-` and `BUY-` codes. |
| 5 | APMC Commodity & Effective-Dated Commission | UNVERIFIED | Create `Cotton` (kg, 2% commission), then update commission effective today. | Historical sales keep original commission; new sales apply updated rate. |
| 6 | APMC Arrival & Stock Tracking | UNVERIFIED | Record 100 kg Cotton arrival for Farmer. | Arrival shows Net 100 kg, Sold 0 kg, Left 100 kg. |
| 7 | Multi-Buyer APMC Sale (UI) | UNVERIFIED | Sell 40 kg @ ₹100 to Buyer 1 and 30 kg @ ₹110 to Buyer 2 from same lot. | Gross ₹7,300.00, Commission ₹146.00, Net ₹7,154.00; lot Left updates to 30 kg. |
| 8 | Multi-Buyer APMC Sale (AI Overlay) | UNVERIFIED | Ask AI to sell 40 kg to Buyer 1 @ ₹100 and 30 kg to Buyer 2 @ ₹110. | Single `UniversalPendingOp` card shows both buyers; confirm posts & verifies in Firestore. |
| 9 | AI Missing-Record Workflow (Buyer) | UNVERIFIED | Ask AI to sell to existing Buyer 1 and non-existent `New Traders`. | AI creates `New Traders` confirmation card first, then a separate sale confirmation card with both buyers. |
| 10 | AI Missing-Record Workflow (Worker) | UNVERIFIED | Ask AI to credit ₹500 to non-existent Worker `Mahesh New`. | AI proposes creating Worker `Mahesh New` first; after confirm, stages a separate transaction card. |
| 11 | Confirmation Card Expiry & Single-Use | UNVERIFIED | Trigger an AI write card, confirm once; also wait >10 min on another card. | Already-saved card blocks replay; expired card shows expiry warning and refuses write. |
| 12 | Typed Confirmation & Cancellation Bypass | UNVERIFIED | Reply `"confirm"`/`"હા"`/`"हां"` or `"cancel"` to a pending card. | Executes/cancels immediately without another Gemini round-trip. |
| 13 | Persistent AI Chat & Overlay Close/Back | UNVERIFIED | Open AI overlay, send message, kill app, reopen; test close button & Android back gesture. | Overlay renders above header with visible close button; history & active workflow persist; back closes cleanly. |
| 14 | Voice Input (STT) in EN/GU/HI | UNVERIFIED | Switch voice selector EN -> ગુજ -> हि; dictate a short entry in each. | Mic permission prompt works cleanly; speech transcribes in selected script. |
| 15 | Text-to-Speech (TTS) Playback | UNVERIFIED | Tap speaker toggle on AI response in EN, GU, and HI. | Spoken audio matches selected language without crashing on missing voice pack. |
| 16 | Trilingual UI Switching (EN/GU/HI) | UNVERIFIED | Toggle language EN -> GU -> HI and visit APMC Hub, Parties, Arrivals, Sales, Finance, Queue dialog. | All labels switch immediately with zero untranslated English fallbacks. |
| 17 | Light/Dark Theme & Edge-to-Edge Insets | UNVERIFIED | Toggle light/dark mode and rotate/open keyboard in AI overlay & APMC forms. | Heritage forest-green (`#0F3D2E`) & brass (`#D4AF37`) remain legible; no status/nav bar overlap. |
| 18 | APMC Offline Mode & Queue Sync | UNVERIFIED | Enable Airplane Mode, record Farmer payment & Sale, inspect Queue dialog, disable Airplane Mode. | Banner shows offline queued count; dialog lists `PENDING_SYNC`; auto-syncs FIFO on reconnect. |
| 19 | Offline Conflict Review | UNVERIFIED | Queue a reversal offline, reverse the same doc from another session, reconnect. | Entry transitions to `CONFLICT` badge with review message; does not silently overwrite. |
| 20 | Schema v3 Encrypted Backup & Pre-Restore Preview | UNVERIFIED | Save Keystore passphrase, create encrypted v3 backup, verify preview dialog before restoring. | Preview shows new vs skipped counts for Workers + all 14 APMC collections; safety snapshot saved first. |
| 21 | Google Drive Single-File Auto-Backup (PATCH) | UNVERIFIED | Connect Drive OAuth, enable Auto-Backup on update, edit a Worker or Sale twice. | Only one canonical JSON file exists in `Drive / Bharat Traders` and updates in place via `PATCH`. |
| 22 | PDF Rendering (Noto Fonts) & WhatsApp Share | UNVERIFIED | Export Worker Statement PDF and APMC Farmer/Buyer PDF in Gujarati/Hindi; share via WhatsApp. | Gujarati & Devanagari glyphs render cleanly with no tofu boxes; WhatsApp share intent attaches PDF. |
