# Live Business Modules and Data Ownership Map

**Reference:** deployed Worker inspection and read-only D1 schema inventory, 2026-12-16. This is a conservative map: only explicitly observed storage names are called out as confirmed. Unverified record-type names are intentionally not guessed.

## Main application data
- `app_records` stores the principal business workspace as JSON payloads, keyed by `record_type` and `record_id`.
- Confirmed live record key: `pos_state/main`. This shared state contains the POS/business workspace and branch data used by POS, inventory, customers, suppliers, orders, payment records, and operational screens.
- `app_settings` stores keyed JSON settings. Confirmed key: `application_state`. The legacy state endpoint restricts cashier writes to a limited set of operational collections; cashiers cannot replace the full application state.
- `audit_logs` records staff actions, entity type/id, details, and timestamps.
- `schema_migrations` tracks applied schema changes. Rebuild migrations must be isolated and versioned; do not apply them to production during development.

## Relational modules
| Module | Live tables observed | Notes |
|---|---|---|
| Staff, login and sessions | `staff`, `sessions`, `login_attempts` | Session rows reference staff; deleting staff cascades to sessions. Preserve password security, lockout and session expiry behavior. |
| Accounting | `accounting_accounts`, `accounting_journals`, `accounting_journal_lines`, `accounting_final_reports`, `accounting_settings` | Relational accounting model with journal-line relationships. Preserve double-entry integrity and report snapshots. |
| Branch transfers | `branch_transfers`, `branch_transfer_archives` | Explicit transfer workflow and history/archive. |
| Stock requests | `stock_requests` | Explicit request records and status workflow. |
| Documents | `business_documents`, `document_counters`, `document_branch_settings`, `document_branch_banking` | Documents have branch settings, banking details and number sequences. |
| Notifications | `notification_reads`, `device_tokens` | Read state and device registration are persisted separately. |
| Receipts | `receipt_number_sequence` | Receipt numbering must remain collision-safe across branches/devices. |

## Business modules to preserve in the new UI
These are present in the deployed application navigation and/or route handlers. They should be implemented as distinct screens/actions while retaining their current relationships and permissions:
1. POS catalogue, cashier cart, sales, receipts and cashier history.
2. Branch inventory, low-stock view, stock requests and request history.
3. Customers, customer balances/credit receipts and customer performance.
4. Suppliers, payment vouchers, payment requests and payment verification.
5. Orders and vouchers, including receiving/authorization actions.
6. Ledgers, chart of accounts, journals, trial balance, accounting reports and final reports.
7. Payroll and accountant dashboard.
8. Business documents, quotations and conversion to sales/orders.
9. Branch transfers, approval workflow and transfer history.
10. Staff administration, activity/audit history, notifications and branch tools.
11. Currency/exchange-rate settings and all tender/payment modes, including virtual payment balances.
12. Receipt output/export/reporting: transaction exports and day/week/month/year PDF reporting.

## Payment and balance integrity
- The sale API validates that payment legs reconcile to the sale total.
- Supported payment flows include Cash, Credit, EcoCash, Bank/Swipe and Direct Deposit (verification applies to eligible electronic modes).
- An offline sale containing electronic payment legs is replayed with `offlinePendingVerification: true`; it is not treated as verified merely because the sale was accepted.
- Payment voucher requests record branch, payee, amount, currency, mode and reference. The live voucher handler validates USD/ZWG and Cash/Bank/EcoCash modes.
- Verification checks the sale branch and rejects already-verified legs to prevent a second balance change.
- Keep tender types, virtual balances, payment verification state, credit balances and receipt numbering as separate concepts. Never silently convert one into another.

## Branch and role ownership
- Staff identity carries an assigned branch for manager, accountant and cashier/worker operations.
- Cashier data must be constrained to the assigned branch and the cashier must not choose a branch at sign-in.
- Manager operational actions are branch-limited.
- Administrator operations can span branches and include staff administration and accounting controls.
- Accountant is a distinct workspace; do not embed its dashboard in the administrator dashboard. The exact accountant API permissions remain a verification item, not an assumption.

## What remains to verify before implementation
- Enumerate all live `app_records.record_type` values and the complete `pos_state` JSON shape using a successful read-only D1 query.
- Trace every UI screen's read/write payload and validation rules.
- Verify the live staff role constraint against deployed account-creation logic and migration history.
- Confirm all payment-mode balance field names and accounting postings from the live data model.
- Build an isolated test database with synthetic data, then test each role, branch and offline-sync scenario.
- Do not copy production customer/staff/business rows into the rebuild environment. Use synthetic fixtures and a separately approved migration/cutover plan.
