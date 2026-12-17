# Wimbrooke production parity inventory

Status: initial reverse-engineering inventory, derived from the read-only production source backup:
`backups/cloudflare/wimbrooke-enterprise-api-live-2026-12-11.js` on branch `native-apk-live-production`.

This is a native Android rebuild plan, not a replacement backend. The Cloudflare Worker, production database, existing website, accounts and records remain unchanged.

## Native app requirements

- Kotlin + Jetpack Compose native UI; no WebView, Chrome Custom Tabs, or embedded website.
- Preserve the production product's information architecture, screen names, visual language, workflows, permissions and data semantics.
- API origin: `https://wimbrooke-enterprise-api.wimbrooke-investments-pvt-ltd.workers.dev/`.
- Use the existing bearer-token authentication contract. Never hard-code credentials or tokens.
- Restore an existing session on launch; remain signed in until explicit sign-out or server-side invalidation.
- Online/offline support must be explicit per operation. Queue only operations designed to be safely replayed; do not represent an unverified electronic payment as paid.
- Keep local offline data scoped to the authenticated user and assigned branch. Cashiers do not choose a branch; their branch is assigned by their account. Admin branch selection follows sign-in.
- Sync must be idempotent/conflict-aware and must not overwrite newer shared production state.
- Preserve separate Administrator, Manager, Accountant and Cashier experiences. Accountant dashboard is a distinct dashboard, not nested inside Administrator dashboard.

## Screens and modules found in production UI

- Sign-in and session restoration
- POS & Catalogue / POS Sales
- Cashier workspace: My Sales, Low Stock, transactions, sales history, receipt history, new sale, checkout, payment verification, receipt and print settings
- Administrator workspace: branch management, staff and activity, stock requests, branch transfers, orders and vouchers, payroll, reports and analytics, customer database, supplier database, documents, currency/exchange rate, ledgers and accounts, accounting and finance
- Manager dashboard: branch sales, branch transfers, stock requests and branch reports
- Accountant dashboard: branch transfers and reports/analytics
- Accounting workspace: chart of accounts, journals, opening balances, trial balance, accounting reports, final reports and exchange-rate settings
- Documents: quotations and invoices
- Notifications and notification read state
- Receipt export/print/share and PDF/CSV/Excel report exports

## API paths observed in the production client

These are paths referenced by the production UI/client source. The HTTP method and permission rules must be confirmed against the corresponding Worker handlers before each native feature is implemented.

### Authentication and shared state
- `/api/auth/login`
- `/api/auth/me`
- `/api/auth/logout`
- `/api/state`
- `/api/pos/state`

### Cashier and POS
- `/api/cashier/sales`
- `/api/cashier/receipts/`
- `/api/cashier/stock-requests`
- `/api/cashier/stock-requests/clear-approved`

### Administration and operations
- `/api/admin/activity`
- `/api/admin/staff`
- `/api/admin/stock-requests`
- `/api/admin/stock-requests/clear-approved`
- `/api/admin/orders/`
- `/api/admin/orders/clear`
- `/api/admin/vouchers/`
- `/api/admin/vouchers/clear`
- `/api/admin/credit-receipts/`
- `/api/admin/pos/exchange-rate`
- `/api/admin/document-settings`
- `/api/branch-transfers`
- `/api/worker/payment-requests`
- `/api/documents`

### Accounting and finance
- `/api/admin/accounting/bootstrap`
- `/api/admin/accounting/accounts`
- `/api/admin/accounting/journals`
- `/api/admin/accounting/reports`
- `/api/admin/accounting/trial-balance`
- `/api/admin/accounting/final-reports`

### Notifications and setup
- `/api/notifications`
- `/api/notifications/read`
- `/api/notifications/device-token`
- `/api/setup/status`
- `/api/setup/admin`

## Production behaviours confirmed in client source

- Online sign-in sends `POST /api/auth/login` with JSON `{ identifier, password }`; successful response must contain both `token` and `user`.
- Session restoration calls `GET /api/auth/me` with `Authorization: Bearer <token>`.
- Shared POS state uses revision-aware writes (`expectedUpdatedAt`) and handles HTTP 409 by fetching the latest state before reconciling.
- The production client already contains offline restoration and a native bridge hook for scoped API response caching and offline branch-transfer access. The native rebuild must inspect and preserve the full offline contract rather than invent a second data model.
- Notification retrieval is authenticated and client-side polling avoids refresh while the app is hidden/offline.
- Sales history is authenticated and branch/user context is enforced by the existing production service.

## Remaining reverse-engineering before feature implementation

1. Read the Worker handler for every route above and record method, request/response schema, role checks, branch scoping and side effects.
2. Enumerate all production navigation tabs, modal flows, field definitions and payment methods from the full source.
3. Confirm the native login request against the read-only route implementation; do not send test mutations to production.
4. Define local persistence, outbox/idempotency keys, sync conflict policy and offline receipt generation.
5. Implement and test each role's full workflow before declaring feature parity.


## Deployed Cloudflare source audit — 2026-12-17

A read-only inspection of the connected Cloudflare account on 2026-12-17 confirmed that the deployed Worker is `wimbrooke-enterprise-api`, with a 100% production deployment and a D1 binding named `DB` connected to `wimbrooke_enterprise`. This is a current deployment/configuration inspection, unlike the 2026-12-11 source backup referenced above. The Worker source was retrieved through the Cloudflare API for static review only; no request was sent to the application API and no production data was changed.

The deployed Worker source contains route handlers and client references for these functional areas:

- Setup and authentication: setup status/first-admin setup, login, current-user session, logout.
- Shared POS state: revision checks and branch-scoped POS state read/write.
- Cashier sales: sales list/create, receipt edit/void/reprint, credit receipt payment.
- Payment verification: pending payment-verification list and verify action.
- Stock requests: cashier create/list/clear-approved; administrator list/update/delete/clear-approved.
- Branch transfers: list/create, archive, receive and reject.
- Orders and vouchers: order list/clear/delete/receive; voucher list/clear/delete/authorize/reject; worker payment requests.
- Staff and activity: staff list/create/update/delete and activity.
- Documents: list/create/update/delete/convert and document settings read/update.
- Accounting: bootstrap, accounts create/update/delete, journals create/delete/post, trial-balance operations, reports and final reports create/list/delete.
- Exchange rate, notifications, notification read state and device-token registration.

These are source-observed route families; each action still requires a separate contract/permission review. A route appearing in the Worker does not by itself prove that every role can use it or that the native app already implements it.

## Native API coverage snapshot — 2026-12-17

A static scan of the current native `MainActivity.kt` found direct API references for authentication, POS/shared state, cashier sales/receipts, branch transfers, notifications, cashier/admin stock requests, documents, exchange rate, staff/activity, and accounting bootstrap/accounts/journals/reports.

The following deployed route families are not currently represented as direct native API calls in that source scan and therefore remain parity items to inspect: payment verification list/verify; worker payment requests; credit-receipt settlement; order and voucher action endpoints; document-settings read/write; accounting final-report and trial-balance actions; notification device-token registration; and setup/first-admin endpoints. Some visible native screens may display cached/shared POS state instead of calling the dedicated route, so these are marked as unverified/partial rather than automatically classified as missing.

Other areas needing a screen/action-level audit include branch management, asset register, debtor/customer settlement, full catalogue administration, split-payment verification, payroll operations, and the exact role/branch permissions for every action. The presence of a native menu or screen is not sufficient evidence of full workflow parity.

## Audit safety and limits

- This audit used Cloudflare's read-only Worker architecture inspection and Worker source retrieval on 2026-12-17, plus static reading of the native source branch.
- No live application endpoint was called; no production records, users, balances, settings, D1 rows, Worker code, routes or deployments were changed.
- No APK build, GitHub build, CI pipeline or deployment was started.
- This is a stronger source audit than the 2026-12-11 backup-only inventory, but it is not yet a completed one-to-one functional parity sign-off. Request/response schemas, role gates, UI flows and offline replay behavior still need to be reconciled action by action.


## Additional Worker permission and action findings — 2026-12-17

Static inspection of the deployed Worker handlers confirms these important constraints:

- **Pending electronic payment verification:** Administrator and Manager only. Managers are restricted to their assigned branch; administrators can review across branches. The action verifies one selected payment leg, requires a transaction reference, and only accepts the supported electronic modes (EcoCash, Bank / Swipe, Direct Deposit). Native direct route calls for listing and verifying these payments were not found in the current source scan.
- **Credit receipt settlement:** Administrator only. The request includes amount, payment mode and a unique request ID. The Worker treats a repeated request ID idempotently, calculates the remaining balance from the CREDIT payment legs and prior payment history, and records the settlement. Native direct route call was not found.
- **Purchase order receiving:** Administrator or Manager. A Manager can receive stock only for their assigned branch; receipt quantity cannot exceed the remaining quantity and the order must be paid/partially received. Native Orders & Vouchers screen exists, but its direct route/action parity and offline rules need review.
- **Payment voucher authorisation:** Administrator only. The Worker validates voucher status, payment mode/currency and available branch wallet balance before authorising. Native Orders & Vouchers screen exists; its authorisation action must be checked against this exact contract.
- **Supplier payment request:** Assigned Cashier only. It requires payee, positive amount, USD/ZWG, an allowed payment mode and uses the cashier's assigned branch. This action creates a pending voucher/request; it is not equivalent to authorising or paying it. No native direct route call was found.
- **Branch document settings:** Administrator only. GET/PUT controls branch telephone, TIN, address and banking details. The native Documents screen exists, but this settings API/action is not represented in the native direct-call scan.
- **Accounting final reports and trial-balance deletion:** Administrator only. These actions are destructive or finalisation-related and must never be replayed offline. Native accounting screens exist, but the native direct-call scan did not find these dedicated endpoints.
- **Device notification tokens:** Authenticated user. The endpoint registers/removes a device token for push notifications. The native app's notification list/read implementation does not by itself prove push-token registration parity.

These permissions are Worker-confirmed for the inspected handlers. Other routes still require equivalent handler-level review. The native app must preserve these gates rather than granting actions merely because a menu item is visible.

## Next parity implementation order

1. Add the missing read/verify and settlement workflows only after their exact request/response contracts and current native data models are mapped.
2. Map supplier payment requests into the existing cashier workflow without giving cashiers voucher-authorisation rights.
3. Reconcile order receiving and voucher authorisation against the server's status, branch, wallet and stock rules.
4. Add document settings and accounting final-report/trial-balance actions with their administrator-only gates and online-only destructive behavior.
5. Recheck every role menu and screen action against the Worker before declaring parity.


## Screenshot-to-native navigation comparison — 2026-12-17

The user supplied two screenshots of the live Administrator Workspace sidebar. The deployed Worker sidebar markup confirms these workspace entries: POS & Catalogue; Ledgers & Accounts; Currency & Exchange Rate; Quotations & Invoices; Accounting & Finance; Payment Verification; Orders & Vouchers; Payroll; Staff & Activity; Stock Requests; Branch Transfers; Reports & Analytics; Customer Database; Supplier Database; Bluetooth Devices. It also has a separate Branch & Admin Tools area containing branch selection, Manage branches, Auto-Print and receipt-width/calibration controls.

Comparison with the current native source:

- Payment Verification — absent. No native menu item, screen route or direct API call was found.
- Branch & Admin Tools — incomplete. The native administrator flow has branch selection in sign-in/workspace preparation, and printer settings exist in POS/printer screens, but the live sidebar's separate Manage branches control and matching tool layout are not present as a corresponding native module.
- Customer Database and Supplier Database — menu labels exist in the native admin module list, but no matching activeModule screen route was found in the app navigation dispatch. Treat as unconnected, not completed.
- Several listed native modules are not fully wired. The NativeWorkspaceScreen fallback explicitly displays a generic “Connected workspace” message saying that the section is still being connected to its verified production API workflow. Therefore a menu entry alone is not evidence of feature parity.
- Supplier payment requests — no native menu item, screen route or direct Worker API call was found. Worker endpoint is cashier-only and creates a pending supplier payment request.
- Credit receipt settlement — no native screen route or direct Worker API call was found. Worker endpoint is administrator-only.
- Document branch settings — no native settings screen/route or direct Worker API call was found. Worker endpoint is administrator-only.
- Push notification device-token registration — no native registration call was found. Existing in-app notification listing/read support does not prove push registration.
- Accounting final-report save/delete and trial-balance deletion — dedicated native action calls were not found in the current static scan. These are administrator-only and must remain online-only.

Existing native routes do include screen implementations for several other modules (POS, cashier history, documents, notifications, payroll, orders/vouchers, staff/activity, stock requests, accounting, exchange rate, reports, branch transfers and printer), but each action still needs its own API/permission/offline verification. Do not label the entire feature set complete based only on the route name.

The screenshot comparison is an explicit correction to earlier broad progress descriptions: native menu coverage and production feature completion are different measures.


## Native feature implementation update — 2026-12-17

- Added a native Payment Verification screen and connected it to the deployed Worker GET and POST routes. Administrator sees all branches; Manager requests are limited to the assigned branch by the Worker and the native request. The screen displays pending receipts and individual electronic payment legs, requires a transaction reference, and asks for confirmation before posting the verification. It supports only the Worker-approved modes; the server remains responsible for journal validation, wallet updates, audit logging and duplicate/already-verified protection.
- Added Payment Verification to the Administrator and Manager native workspace navigation and connected its screen route.
- Customer Database and Supplier Database were rechecked: a native read-only screen and route do exist. It loads and caches records from POS state, but does not yet provide profile create/edit/delete or supplier payment request actions. Earlier screenshot comparison wording that said the screens were absent is superseded; their mutation/workflow parity remains incomplete.
- Payment Verification is source-committed only. No compile, APK build, device test, or live API transaction was run. It must be compile-checked before release.


## Additional native workflows committed — 2026-12-17

- Payment Verification: native Administrator/Manager screen, production list and verify endpoints, payment reference required, confirmation step, server-enforced branch/role and accounting validation. Source-level checks passed; no compile/device/live transaction test.
- Branch Document Settings: administrator-only screen reads and updates the deployed `/api/admin/document-settings` contract for branch phone, TIN, address and bank account details. It is online-only; no local draft is represented as saved. Source-level checks passed; no compile/device/live write test.
- Supplier Payment Request: cashier-only screen posts to `/api/worker/payment-requests`, validates payee and positive amount, supports USD/ZWG and Cash/Bank/Swipe/EcoCash, and clearly states that submission is a request only—not authorisation or payment. Server assigns the cashier's branch. Source-level checks passed; no compile/device/live transaction test.

Still outstanding: customer/supplier profile mutations and supplier payment request status/authorisation in the admin voucher screen; credit receipt settlement; branch management tools; voucher authorise/reject; purchase-order receiving; push device-token registration; accounting final-report and trial-balance actions; complete parity verification of existing screens and their offline/sync behavior. Do not call the full app complete until these are implemented and tested.


## Consolidated Cloudflare-to-native remaining work audit — 2026-12-17

This audit compares the deployed Worker source retrieved read-only from Cloudflare with the current native `MainActivity.kt` on `native-apk-live-production-fresh`. It is a static source comparison, not a live transaction test. The user’s supplied Administrator sidebar screenshot is the reference for the visible workspace menu.

### Confirmed Cloudflare features/actions not yet connected in native source

1. **Fixed Asset Register** — Cloudflare workspace contains `state.assets` and asset-register UI/actions (add/edit/delete/clear). No native asset-register screen, route or matching UI/action was found.
2. **Branch Management** — Cloudflare has the separate Branch & Admin Tools area and Branch Management modal for adding and deleting branches, including checks that prevent deleting branches with linked transactions. Native has branch selection but no equivalent branch-management screen/actions.
3. **Credit receipt settlement** — Worker `POST /api/admin/credit-receipts/:id/payment` is administrator-only; records Cash/EcoCash/Bank-Swipe/Direct Deposit payment with request ID, updates outstanding balance/history and creates a draft accounting journal. No native call or settlement UI was found.
4. **Purchase order receiving** — Worker `POST /api/admin/orders/:id/receive` supports admin/manager and validates branch, manager assigned-branch scope, paid/partially received status and received quantity. Native order/voucher screen exists, but no direct receive endpoint/action was found.
5. **Payment voucher authorise/reject** — Worker `POST /api/admin/vouchers/:id/authorize` (admin-only) and reject route (admin/manager role per handler) update payment and audit state. Native order/voucher screen exists, but no direct voucher action calls were found.
6. **Supplier payment authorisation queue** — Cloudflare procurement UI includes a Payment Authorisations queue with pending/paid status, method selection and authorise action. Native has cashier request submission, but no corresponding administrator queue/status/authorisation UI or voucher endpoint calls.
7. **Saved accounting final reports** — Worker GET/POST/DELETE `/api/admin/accounting/final-reports` supports saved financial statement snapshots and deletion. Native accounting reports are present, but no calls to these final-report endpoints were found.
8. **Trial Balance deletion controls** — Worker DELETE `/api/admin/accounting/trial-balance` deletes complete posted journals by account/currency/branch or all in scope. Native has accounting reports but no corresponding endpoint calls or destructive confirmation workflow.
9. **Push notification device registration** — Worker POST/DELETE `/api/notifications/device-token` registers/removes device tokens. Native in-app notification loading/read is present, but no device-token registration lifecycle was found.
10. **Setup/first administrator flow** — Worker `/api/setup/status` and `/api/setup/admin` exist. No native first-time setup flow/API calls were found; verify whether the deployed Wimbrooke installation exposes this to users before deciding whether it belongs in the APK.

### Present in native screens, but not yet proven at full Cloudflare parity

- **Customer and Supplier Database:** native screen exists and loads cached POS-state records. The full Cloudflare profile workflows (create/edit/delete, contacts, balances and supplier-related actions) need comparison; do not treat read-only listing as complete.
- **Ledgers & Accounts / Accounting & Finance:** native accounting bootstrap, accounts, journals and reports calls exist. The separate full fixed-asset register, saved financial statement snapshots, trial-balance controls and all production ledger actions still need coverage.
- **Orders & Vouchers:** native screen exists and shared state is available, but the receiving, voucher authorise/reject, and payment-authorisation queue actions listed above are missing direct native endpoint calls.
- **Quotations & Invoices / Documents:** native document list/create/edit/convert/delete paths exist; branch document settings are now connected. Compare all production document fields, numbering, PDF output, permissions and branch defaults before sign-off.
- **Notifications:** in-app feed/read actions exist; push device token registration/removal is missing.
- **Admin sidebar tools:** native auto-print preference and printer/test-print UI exist, but compare live Auto-Print behaviour and thermal calibration/receipt-width controls one-to-one. Branch manager tool is missing.
- **POS & Catalogue:** native POS screen and shared state calls exist; verify every catalogue edit, stock mutation, virtual balance, debtor/creditor, customer, and payment workflow against the live web workspace.

### Already connected in native source (source-level only)

- Authentication/session: login, current user, logout.
- POS state/revision and shared state retrieval.
- Cashier sales and receipt edit/void/reprint paths.
- Branch transfers; cashier and admin stock requests.
- Documents; staff and activity; exchange rate.
- Accounting bootstrap, accounts, journals and reports.
- Notifications feed/read; payroll; report exports.
- Payment Verification (new native screen), Branch Document Settings (new native screen), and Cashier Supplier Payment Request (new native screen).

### Priority order for the remaining native work

1. Fixed Asset Register and Branch Management (visible live workspace functionality).
2. Administrator Supplier Payment Authorisations queue plus voucher authorise/reject.
3. Credit receipt settlement.
4. Purchase order receiving.
5. Saved final accounting reports and Trial Balance controls.
6. Push notification registration/removal.
7. Full customer/supplier, POS/catalogue, document and role-permission parity audit; finish receipt/PDF design comparisons and offline sync safety checks.

No Cloudflare Worker code, production data, accounts, routes or deployments were changed. No APK/CI build or live business transaction was run. This audit does not claim compile or device-test success.


## Additional native parity actions — 2026-12-17 (latest source readback)

The following items from the consolidated audit above have now been added to `MainActivity.kt` on `native-apk-live-production-fresh` and verified by reading the committed file back:

- **Purchase order receiving:** Orders & Vouchers screen now exposes quantity entry for PAID / PARTIALLY_RECEIVED orders and calls `POST /api/admin/orders/:id/receive` with the verified `branch` and `quantity` fields. The server updates branch stock and received quantities. Online-only; no local stock mutation.
- **Voucher authorisation/rejection:** Pending vouchers now expose administrator actions. Authorise calls `POST /api/admin/vouchers/:id/authorize` with `branch`; reject calls `POST /api/admin/vouchers/:id/reject` with `branch` and `reason`. The screen keeps these actions online-only and the Worker enforces administrator-only permission and wallet sufficiency for authorisation.
- **Credit receipt settlement:** Customer Database now calculates open credit balances from the saved receipt payment legs and payment history, and calls the administrator-only `POST /api/admin/credit-receipts/:id/payment` using `amount`, one of CASH / ECOCASH / BANK / SWIPE / DIRECT DEPOSIT, and a unique request ID. The server remains authoritative for debtor balance validation, wallet update, receipt history and draft journal creation.
- **Branch Management:** Added an administrator screen for adding branches and deleting only unused branches. It preserves the production 60-character/name uniqueness rules, receipt-setting defaults, one-branch minimum and linked sales/orders/vouchers/assets protection. Shared-state writes use the production optimistic revision/baseline contract.
- **Fixed Assets & Depreciation:** Added the fixed-asset register with production fields/defaults (10% residual value, 20% rate, straight-line or reducing-balance method, current-year acquisition default), depreciation/NBV display, add/delete/clear actions. Editing existing assets remains outstanding. Shared-state writes use the production optimistic revision/baseline contract.
- **Saved final accounting reports:** Accounting & Finance now loads the saved report index, finalises the selected branch/date-range snapshot with the verified `{branch, from, to}` request body, and deletes an individual snapshot without deleting underlying journals.
- **Trial Balance controls:** Ledgers & Accounts now exposes individual account/currency cleanup and all-posted-entry cleanup with confirmation dialogs, using the verified DELETE query parameters. These operations delete complete posted journals to preserve double-entry integrity.
- **Document settings schema correction:** Native bank-detail loading now maps the Worker’s snake_case banking response fields to the native form fields; save continues to send the Worker’s camelCase request fields.

### Still outstanding / not verified

- Customer and supplier profile create/edit/deactivate/delete controls are not yet fully mirrored in the native database screen. The previous native customer/supplier screen remains primarily a saved-record view, with credit settlement added separately.
- Saved final accounting report PDF download/visual parity is not yet implemented in the native accounting screen; the saved snapshot list/finalise/delete actions are present.
- Push device-token registration cannot yet be wired: the native Gradle/manifest currently has no Firebase Messaging dependency or Google Services configuration. Do not send a fabricated token to the Worker.
- Compare and implement the production thermal printer calibration/receipt-width workflow and verify Bluetooth/USB output on actual hardware.
- Complete exact parity checks for catalogue edits, customer/supplier operations, document settings, accounting, role permissions, receipt totals (including paid/balance due), and offline synchronization.
- No compilation, APK build, emulator/device test, live API write, or production transaction has been run. The changes are source commits only; a full compile and test pass remains required before any release.


- **Manager purchase receiving access:** The Orders & Vouchers screen is now reachable from the Manager workspace for the manager's assigned branch. Managers can receive eligible paid orders; voucher authorise/reject controls remain hidden from managers because the Worker restricts those actions to administrators.
- **Receipt paper width:** Administrator POS now offers the production widths 58mm, 80mm, 110mm and A4. Selection updates the active branch's `receiptSettings.paperWidth` through the optimistic shared-state PUT contract. This is source-only; physical print alignment has not been tested.


- **Customer and Supplier Database mutations:** The native database screen now includes add/edit forms for customer and supplier profiles, online optimistic-revision saves, activate/deactivate controls, and protected deletion. Customer deletion is blocked when sales or outstanding balances exist; supplier deletion preserves historical purchase-order/voucher records, matching the production behaviour. This remains source-level only and has not been compile- or device-tested.


## Further outstanding work completed — 2026-12-17

The following source changes were committed to the native development branch and verified by reading the file back:

- **Saved final accounting PDF export:** The native app now fetches an individual locked snapshot using the production GET `/api/admin/accounting/final-reports?id=...` contract and exports the returned `payload` as a multi-page A4 PDF. The PDF includes the official report header, locked snapshot reference, reporting period, currency summaries, balance-sheet account lines, trial balance and posted journal register. Finalising a report also opens the PDF save flow, matching the production web workflow.
- **Offline final-report access:** The final-report index and retrieved snapshot payloads are cached using the app's encrypted preferences. Cache keys are scoped to a SHA-256 digest of the active bearer token so one signed-in account does not display another account's cached report list. A previously downloaded snapshot can be exported while offline; a snapshot never downloaded to the device still requires a connection.
- **Supplier Payment Authorisations queue:** The Orders & Vouchers workspace now has a distinct Payment Authorisations tab, shows pending and paid voucher requests, and lets administrators choose Cash, EcoCash, Bank / Swipe or Direct Deposit before authorisation. The method change uses the revision-aware shared-state contract; authorise/reject continue through the dedicated Worker endpoints. Cashiers and managers do not receive authorisation controls.
- **Receipt paid/credit details:** Native receipt PDF now includes Amount Paid, Credit Status and Balance Due. The amounts are derived from the saved payment legs and payment history, rather than treating the credit leg as cash received.

### Remaining release blockers

- **Historical push blocker (superseded 2026-12-17):** At the time of this earlier audit, Firebase Android configuration was missing. A later read-only verification found the matching `google-services.json`, Firebase Messaging setup, manifest service/permission and Cloudflare Worker sender/secret binding. Real push delivery and credential validity remain untested.
- **Final parity verification:** Full production-to-native comparison remains necessary for the catalogue and inventory editors, complete document/PDF workflows, all POS payment and wallet operations, printer calibration/test alignment, all role/branch permissions, and offline queue conflict/recovery paths.
- **Validation:** No Gradle build, APK build, GitHub Actions run, emulator/device test, physical printer test or live business transaction has been run. The changes are source commits only and are not yet release-certified.

The receipt PDF additions are additive to the existing receipt layout; the existing original logo resource remains unchanged. The live website, Cloudflare Worker, production D1 records, balances, users and deployments remain untouched.


- **Thermal receipt calibration:** Administrator POS now has a dedicated confirmation-protected calibration print. It prints a clearly marked test receipt using the currently selected 58mm / 80mm / 110mm / A4 receipt layout through the connected Bluetooth/USB ESC/POS printer. It creates no sale, receipt record, wallet movement or accounting entry. Actual paper alignment remains untested until a physical printer is connected.
- **Role navigation reconciliation:** Restored Payment Verification and Document Settings to the Administrator workspace menu and exposed Orders & Vouchers to Managers. Manager purchase receiving remains restricted to the manager's assigned branch; manager voucher authorisation controls remain hidden.
- **Supplier authorisation payment method:** Administrators can change a pending voucher's payment method before authorising it. The update uses a fresh server state, expected revision and baseline state; supported methods match the Worker allow-list.

The prior “Still outstanding / not verified” bullets above are historical audit notes and are superseded by the dated implementation updates where applicable. Firebase project configuration is now present; real push delivery remains unverified. Complete catalogue/POS/document/role/offline parity and physical printer verification remain open.


- **Payment voucher PDF export:** Administrator voucher cards now download a standalone A4 voucher PDF with reference/status, payee, PO, amount, payment method, branch, invoice/reference, request/authorisation/rejection audit details and notes. The original Wimbrooke logo is included without distortion. Export is local and does not change voucher status or balances.


- **Full procurement register controls:** The native Orders & Vouchers screen now reads the branch-projected `orders` and `vouchers` arrays returned by `GET /api/pos/state?branch=...` (the Worker then persists them to `branchOrders` and `branchVouchers`). It now supports administrator purchase-order creation, approval (creating the matching pending payment voucher), invoice-reference edits mirrored to linked vouchers, deletion of pending orders, and confirmed register clearing. It also supports deletion of pending vouchers and confirmed voucher-register clearing. These shared-state mutations use the Worker optimistic revision/baseline contract. Managers only see their assigned branch's purchase orders and can receive eligible paid orders; they do not see voucher controls.
- **Branch context:** The procurement screen now opens on the administrator's currently selected branch or the manager's assigned branch, rather than defaulting to the first branch in the list.


- **Catalogue Management:** Added a dedicated administrator screen and workspace navigation entry. It supports adding stock/services, editing name/description/type/UOM/selling price/stock/minimum/maximum/reorder quantity, switching saleable/internal-use classification, activate/deactivate, and protected confirmation before deleting a catalogue profile. Deletes preserve historical sales, purchase orders and branch stock records. Changes use the production projected branch state and revision/baseline shared-state PUT contract; stock changes are scoped to the selected branch by the Worker.


- **Virtual payment balances:** Restored the branch wallet display in POS for Cash, EcoCash, Bank / Swipe and Direct Deposit, in both USD and ZiG. The values come from the Worker-projected branch wallet balances and are included in the encrypted offline branch snapshot; offline display is labelled as last saved rather than live.


- **Offline payment verification requests:** The pending-payment list is now cached in encrypted app storage for offline review. Managers/admins can enter a transaction reference and queue the verification request while offline. The UI clearly labels it **QUEUED OFFLINE — NOT VERIFIED** and explicitly states that no balance changes until the Worker confirms it. A network-constrained WorkManager task checks the current pending list before posting the reference, so a timeout after a successful server update does not double-credit the virtual balance. Invalid requests remain queued with an error for review.


- **Active workspace navigation:** The actual `NativeWorkspaceScreen` menu (not the older unused workspace composable) now exposes Catalogue Management, Fixed Assets, Branch Management, Payment Verification and Document Settings to administrators; Payment Verification and branch-scoped purchase receiving to managers; and Supplier Payment Request to cashiers. This closes the menu/route visibility gap for those screens.


- **Payment verification refresh cadence:** The native pending-payment queue now refreshes every five seconds while the screen is open, refreshes when connectivity returns, and schedules queued offline references through network-constrained WorkManager for background completion.


- **Historical push integration dependency check (superseded 2026-12-17):** This earlier check predates the Firebase configuration commit. See the dated Firebase push source verification below for the current configuration status.


## Firebase push source verification — 2026-12-17

A fresh read-only check of the current development branch and Cloudflare Worker configuration confirms:

- `android-native/app/google-services.json` is present and includes the exact Android application ID `zw.co.wimbrooke.investments.wp` in Firebase project `wimbrooke-403fd`.
- The Android Google Services Gradle plugin and Firebase Messaging dependency are present; the manifest declares the messaging service and Android 13+ notification permission.
- The sign-in/session restoration flow registers the FCM token after authentication; token refresh re-registers the refreshed token; sign-out attempts token unregistration before the API logout.
- The Cloudflare Worker contains the authenticated `/api/notifications/device-token` route and Firebase HTTP v1 sending implementation.
- A read-only Cloudflare secret-binding listing confirms that `FIREBASE_SERVICE_ACCOUNT_JSON` is bound to the Worker as a secret-text binding. The secret value was not retrieved or exposed, and this check does not prove that the credential is valid or that a real push was delivered.

This is source/configuration verification only. No live push test, APK build, emulator/device test, production transaction, Worker edit or deployment was performed. Physical printer alignment and end-to-end online/offline sync still require later device validation. The native app is not yet release-certified.


## Role navigation and cashier POS correction — 2026-12-17

- Fixed the active application router so Cashiers can open the POS Catalogue using their assigned branch without a branch-selection step. Managers continue to open POS & Sales. Administrators continue to select a branch first and land in POS Catalogue.
- POS back navigation now returns non-administrator users to their own workspace instead of an Administrator Dashboard route.
- Added Payment Verification and Orders & Vouchers to the Manager dashboard shortcuts, matching the already-authorised manager routes and assigned-branch restrictions.
- Removed the unused legacy workspace composable that displayed navigation-only placeholders. The active workspace remains the role-specific `NativeWorkspaceScreen`; if an unknown route is ever reached, its fallback now states plainly that the native screen is not mapped rather than implying a live workflow is connected.

Source changes are committed to `native-apk-live-production-fresh`. This was a source-level navigation correction only; no APK build, Gradle compile, emulator/device test, production data write or deployment was performed. The remaining production-to-native parity audit is still required before release.


## Account-bound offline queue hardening — 2026-12-17

- Cashier sale sync jobs now carry the originating cashier ID and assigned branch, verify the live bearer token with the Worker-backed `/api/auth/me` identity before submitting, and compare the encrypted cached profile to the same identity. A different signed-in account cannot drain another cashier's queue.
- Successful cashier sync removes only the matching idempotency request from the latest queue snapshot, preserving sales added while a worker is running. Permanently rejected sales remain on-device with a saved rejection reason and are not retried automatically on every later connection.
- Payment-verification, manager stock-request and document-action workers now carry user/branch identity and verify the authenticated account before applying queued actions. The manager/document enqueue paths replace stale jobs created before this identity binding.
- Payroll offline drafts now carry the creating administrator ID. Automatic and manual sync only submit drafts owned by the currently authenticated administrator. Older drafts without an owner ID are retained and marked for administrator review rather than being silently submitted under a different account.

These are source-level safeguards. They have not been exercised by Gradle, an emulator or a device. Offline queues remain subject to full integration and conflict-recovery testing before release.


Additional queue integrity checks in this pass:

- Payment-verification queue entries are now removed individually after confirmed completion, so newly queued references are not overwritten by an older worker snapshot.
- Manager stock-request and document-action workers re-read their current local queues after each successful action and check again before exiting; newer edits remain queued.
- Payroll queue sync merges the worker's retained/conflict records with changes added or edited while sync was running. A second administrator's draft for the same employee no longer replaces the first administrator's draft.

No build or runtime tests have been run. These safeguards still require integration testing.


## Audit history clarification — 2026-12-17

The screenshot comparison and consolidated missing-feature lists earlier in this document are dated snapshots, not the current status. Later implementation records in this same audit supersede those earlier findings where they explicitly document the feature as implemented. In particular, the later entries cover Payment Verification, Branch Management, Fixed Assets, customer/supplier profile mutations, credit settlement, purchase-order receiving, voucher authorisation/rejection, document settings, final accounting report PDF export, procurement controls and Firebase configuration. Items still requiring end-to-end verification are not marked complete merely because source code exists.


## Offline reference coverage additions — 2026-12-17

- Fixed Assets now saves an encrypted local snapshot after a successful online refresh and displays that last-saved register offline. Asset additions/deletions remain online-only and are disabled offline to avoid silently changing a shared company register without a fresh server revision.
- Catalogue Management now caches the branch projection (catalogue, sales and orders) in encrypted local preferences and can display the last saved catalogue offline. Catalogue mutations remain online-only and require the latest Worker revision/baseline.
- Branch Document Settings now caches each branch's official document and banking details encrypted and can display the last saved values offline. Fields and save action are read-only while offline; official document details are not presented as successfully changed until the server confirms them.

This improves offline reference access without pretending server-controlled changes were saved. Full offline write/sync parity for all administrative configuration screens remains a release audit item.


## Backend idempotency blockers for remaining offline auto-submit — 2026-12-17

A read-only inspection of the deployed Worker confirms that these POST handlers currently create new records with server-generated IDs and do not honour a client idempotency key:

- `POST /api/branch-transfers`
- `POST /api/cashier/stock-requests`
- `POST /api/worker/payment-requests`

The native app therefore keeps branch-transfer, cashier-stock-request and supplier-payment-request drafts clearly labelled as local/not submitted, with manual submission after reconnection. Supplier-payment drafts whose submission outcome is uncertain are marked CHECK REQUIRED and cannot be blindly resubmitted from the app. Automatically replaying these requests without backend idempotency could create duplicate transfers, stock requests or payment vouchers after a timeout. Safe automatic replay requires a Worker-side idempotency contract and a controlled backend rollout; no live Worker change or deployment has been made.


- **Supplier payment request offline capture:** Cashiers can now save the request fields in encrypted local storage while offline, review saved drafts, and submit them manually once connected. An uncertain submission is retained as CHECK REQUIRED and the app blocks another submit until the official authorisation queue has been checked. This is intentionally not automatic replay because the current Worker endpoint does not support a client idempotency key.


## Reconciliation of the earlier missing-feature checklist — 2026-12-17

A second read-back of the current native source shows that several entries in the historical consolidated audit above were implemented in later commits. They should not be treated as still missing:

- **Fixed Asset Register:** native Fixed Assets & Depreciation screen is present, including add/delete/clear actions and offline read cache. Editing an existing asset is not currently exposed in the screen and remains a parity gap.
- **Branch Management:** administrator-only Branch Management screen is present, with add branch, protected deletion of branches with linked records, last-branch protection, optimistic revision writes and workspace branch refresh.
- **Credit receipt settlement:** Customer/Supplier Database screen calls the Worker credit-receipt payment endpoint, validates positive amount against outstanding balance, supports Cash/EcoCash/Bank-Swipe/Direct Deposit and uses a unique request ID. Worker returns the remaining balance and draft journal status.
- **Purchase order receiving:** Orders & Vouchers screen contains the dedicated order receiving endpoint and Manager access is scoped to the assigned branch.
- **Voucher authorise/reject and Payment Authorisations:** dedicated Worker endpoint calls and an Administrator-only authorisation tab are present. Manager/Cashier authorisation controls are not exposed.
- **Saved accounting reports:** native code calls the final-report list, save/finalise, fetch/export and delete endpoints; previously retrieved snapshots can be exported offline.
- **Trial Balance deletion:** native code calls the Worker trial-balance deletion endpoint with confirmation flow.
- **Push notification lifecycle:** Firebase Messaging dependency, matching Android client configuration, manifest service, Android 13+ notification permission request, registration after sign-in/permission grant, token refresh registration and best-effort unregistration during logout are present in source.

This reconciliation is based on source read-back only. It does not establish that these flows compile, that the Cloudflare Firebase service-account secret is valid, that FCM delivery succeeds, or that server role/branch rules behave correctly at runtime. The first-admin setup endpoint remains intentionally unimplemented pending confirmation that the production deployment exposes first-time setup to normal app users. Do not enable an alternate administrator-creation path without verifying the Worker security gates.


- **Branch deletion safety refinement:** the administrator branch register now scans all nested business-record collections for branch-linked records before enabling or confirming deletion, rather than checking only sales, orders, vouchers and assets. It still protects the last remaining branch and uses the Worker shared-state revision check. This is a source-level guard; runtime and concurrent-device validation remain outstanding.


- Orders & Vouchers history protection: native clear actions now target only purchase orders still awaiting approval and vouchers still awaiting authorisation. Approved, paid, received and rejected history is retained. This prevents a convenience clear action from erasing completed purchasing/audit history. The server revision guard remains in place; verify the flow on a staging dataset before release.


- **Duplicate-submission safeguards for branch transfers and cashier stock requests:** local drafts now persist a status. If an online submission or a manual retry has an uncertain outcome, the draft is marked `CHECK_REQUIRED` and its submit action is disabled. This also covers a connection failure after the server may already have created the official record. The user must inspect the official transfer/request history before removing the local note or creating a replacement. These operations remain manual; no unsafe automatic replay was added.


## Branding and printer source recheck — 2026-12-17

- The Android manifest points to `@mipmap/ic_launcher` for launcher and round icons. Adaptive icon resources use the Wimbrooke foreground artwork.
- `Theme.Wimbrooke.Starting` uses the Wimbrooke logo vector as the Android splash icon. `MainActivity` installs the splash screen, holds it while initial session restoration/workspace setup completes, and applies a short fade/scale exit animation.
- The native sign-in screen also visibly renders `R.drawable.wimbrooke_logo`; the logo is not missing from the current native sign-in source.
- Thermal receipt printing is wired to the generated receipt PDF, rasterized to ESC/POS for connected Bluetooth/USB printers; Android system printing remains available. This is source-level confirmation only. No actual printer output or APK rendering has been tested.


## Consolidated follow-up — offline cashier payment integrity — 2026-12-17

A comparison of the native checkout/outbox with the read-only production cashier contract found that native offline sales did not mark electronic payment legs as pending verification. The Worker explicitly requires `offlinePendingVerification=true` before it will withhold electronic tender from branch wallet balances. The native offline checkout now adds this flag only when at least one payment leg is not CASH or CREDIT, and the local provisional receipt displays a separate payment-verification-pending status. This is committed on the native branch and source-read-back verified. The Worker and production database were not changed.

The following are still release blockers rather than completed claims: Gradle compilation and automated tests; runtime testing of all role workflows and online/offline reconnect paths; exact PDF side-by-side comparison; physical Bluetooth/USB printer testing; built-in integrated printer bridge; Firebase service-account secret validation and push-delivery test; and remaining route-by-route API parity review. Operations without backend idempotency (branch transfers, cashier stock requests and supplier payment requests) intentionally remain manual after reconnect to avoid duplicate records.


## Offline ZiG exchange-rate consistency — 2026-12-17

A further cashier contract review identified that an offline ZiG receipt must retain the exact administrator rate used when the cashier accepted the sale. The native offline payload now stores that rate, and local receipt rendering uses the saved rate rather than a later cached rate. On reconnect, the cashier sync worker fetches the current branch POS snapshot and compares the current rate with the saved rate before submitting each ZiG sale. If the rate changed, the worker keeps the local sale, marks it for review, and does not submit it at a different value. If the preflight cannot reach the server, it retries. The production Worker and database were not changed. There remains a narrow race if the rate changes after preflight; the Worker validates the final payment total and will reject rather than silently accept a mismatched amount. This is source-level only and still requires compilation and controlled end-to-end testing.

## Build configuration read-back — 2026-12-17

- Android Gradle configuration uses AGP 8.7.3, Kotlin 2.0.21, Compose compiler plugin, JDK 17, and Android compile SDK 35. The GitHub Actions workflow installs Gradle 8.9 and is manual (`workflow_dispatch`); no build was triggered during this audit.
- `applicationId` is `zw.co.wimbrooke.investments.wp`, and the checked-in Firebase config contains a matching Android client entry. This verifies the package/config pairing in source, not FCM service-account configuration or message delivery.
- The native manifest declares internet/network state, notification permission, Bluetooth Classic connect, and USB host support. The printer implementation is standard Bluetooth Classic SPP and USB bulk ESC/POS; integrated built-in printer bridges and BLE GATT are not implemented.
- A literal route comparison between the Worker source and native MainActivity found all core POS, auth, cashier sales/receipt, branch transfer, stock request, documents, notifications, admin staff, order/voucher, accounting, and payment verification route families represented. Additional routes are intentionally located in the Firebase messaging service (device-token), built with dynamic suffixes (clear-approved and ID-specific actions), or intentionally absent (first-admin setup pending a verified secure production setup contract). This is a string inventory only, not proof of each endpoint's role permissions or runtime behaviour.


## Pending-payment receipt presentation — 2026-12-17

When an offline electronic sale syncs successfully, the Worker can create an official sale record whose status is `PENDING PAYMENT VERIFICATION`. The native receipt PDF previously used a generic `CASH RECEIPT` heading for any non-provisional status, which could understate the verification hold. The PDF heading and status line now explicitly identify pending-payment receipts as `PAYMENT VERIFY PENDING`; offline provisional receipts remain clearly provisional and not server verified. The same label logic recognizes both the local provisional status wording and the server's status wording. This was committed and source-read-back checked; visual output still needs PDF/device verification.


## Pending electronic amount separation — 2026-12-17

The cashier receipt model now excludes electronic tender marked `PENDING PAYMENT VERIFICATION` from `AMOUNT PAID`. Cash tender remains counted as received; credit remains tracked as receivable; pending electronic tender is shown separately as `VERIFY PENDING` in the receipt PDF. The same rule is applied to local provisional receipts and server-confirmed sales awaiting payment verification. This avoids presenting an unverified EcoCash/bank amount as already received. Source read-back confirms the logic is present; PDF rendering and payment verification workflows still require runtime tests.


## Firebase Worker secret binding read-back — 2026-12-17

Cloudflare account metadata confirms that the `wimbrooke-enterprise-api` Worker has a secret binding named `FIREBASE_SERVICE_ACCOUNT_JSON` of type `secret_text`. The secret value was not retrieved or exposed. Binding presence alone does not prove that the JSON is valid, that its service account has Firebase Cloud Messaging permissions, or that real device delivery succeeds. A controlled authenticated push test remains outstanding.


## Cashier history pending-tender labels — 2026-12-17

Cashier sales history now annotates non-cash, non-credit payment legs with `VERIFY PENDING` when the server marks the sale as pending payment verification (either the explicit boolean or either recognized status wording). The same annotation is shown for locally queued provisional sales awaiting electronic verification. Cash and credit tender labels remain unchanged. This is a source-level presentation fix committed to the native development branch and read back; it has not yet been compiled or tested on a device.


## Android backup and encrypted local state audit — 2026-12-17

The manifest currently has `android:allowBackup="true"`. A source inventory found encrypted SharedPreferences stores for session credentials, offline workspace data, printer preferences, offline cashier queue, pending cashier sales, cashier sales history cache, notification cache, offline transfers, transfer cache, cashier stock requests, documents, and manager stock-request cache. These stores use AndroidX `EncryptedSharedPreferences` backed by a `MasterKey` in Android Keystore.

No `dataExtractionRules` or `fullBackupContent` resource is currently present in the native app source tree. Because Android Keystore key material is not portable with an ordinary app-data restore, restoring encrypted preference files without the original key can make restored values unreadable. However, broadly disabling backup or excluding every encrypted preference would also mean locally queued sales, requests, and cached records do not migrate to a replacement device. No backup policy or manifest change was made in this audit; this requires an explicit product decision about device migration versus protecting encrypted local state from invalid restore. The source inventory is not a device-level backup/restore test.


## Final bounded native-source pass — 2026-12-17

The final bounded source pass reviewed the Android app/build configuration, manifest, printer transport, Firebase messaging service, notification permission flow, offline cashier queue scheduling, and release documentation.

- Android package/namespace, SDK levels, Java/Kotlin 17, Compose, WorkManager, OkHttp, Firebase Messaging and Google Services plugin are consistently declared in the checked-in Gradle files. This is a configuration inspection, not a successful Gradle resolution or compile.
- The manifest has internet/network state, Android 13+ notification permission, Bluetooth Classic permissions with legacy maxSdk guards, USB-host optional feature, launcher/splash theme and the Wimbrooke launcher icon resource.
- The app requests notification permission on Android 13+ after sign-in and registers the FCM token when permission is granted (or on platforms where runtime notification permission is not required). Token registration errors are currently caught by the UI flow; delivery still requires a controlled device test and a valid Worker service-account secret.
- Cashier offline sales are persisted before the unique WorkManager sync request is enqueued. The worker requires network connectivity, is scoped by cashier ID and assigned branch, and uses exponential backoff. Source inspection confirms the scheduling path; reconnect execution still needs device testing.
- Printer source supports Bluetooth Classic SPP and USB bulk OUT ESC/POS. Compatibility with a particular printer, paper feed/cut behaviour and actual paper output cannot be certified without the target printer and a physical test.
- No additional source change was justified by this bounded pass. In particular, backup policy was left unchanged to avoid risking local offline queues; production Worker/database were untouched.

**Source-work checkpoint:** the planned native source additions and the bounded review are recorded on this development branch. This does not mean the app is release-ready. The remaining mandatory gate is the user's deferred build and verification stage: run the manual APK build, fix any compiler/dependency failures, install and test role flows, offline reconnect, PDF appearance against the approved design, physical printer output, and push delivery. No APK build, GitHub Actions run, production deployment, or production data change was performed in this pass.
