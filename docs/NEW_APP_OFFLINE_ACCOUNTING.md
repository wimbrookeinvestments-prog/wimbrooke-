# Offline accounting and expense handling

## Live permissions and API contract

The inspected production accounting routes `/api/admin/accounting/bootstrap`, `/api/admin/accounting/reports`, `/api/admin/accounting/journals`, and `/api/admin/accounting/final-reports` require the `admin` role. The current API does not grant these routes to managers, accountants, or cashiers. The new app must not widen that access based on UI role labels.

The bootstrap endpoint returns accounts, the latest 60 journals for the selected branch scope, posted trial-balance rows, active branches, and summary counts. Financial reports return posted-journal aggregates for a branch and date range. Finalised reports are locked snapshots; they are not live editable journals.

Manual journal creation accepts `entryDate`, `description`, `branch`, `currency` (USD or ZiG), `exchangeRate`, `sourceType` (MANUAL or OPENING_BALANCE), and 2–50 lines. Each line must reference an active account and contain exactly one positive debit or credit. The server checks that total debits and credits balance. Opening balances are limited to asset, liability, and equity accounts.

## New app foundation

- Accounting bootstrap snapshots and reports are cached in IndexedDB under administrator ID + branch + report date range.
- Cache snapshots are whitelisted to account, journal, branch, trial balance, and summary fields; arbitrary API payload fields are not persisted.
- Offline views are read-only snapshots and show their source/timestamp. They are not current server balances.
- An offline journal can be saved as a local draft after validating date, branch, account activity, line count, source type, and double-entry balance.
- A journal draft is submitted only after an explicit user action while online.
- Before POST, its local state is durably changed to `SUBMITTING — CHECK REQUIRED`.
- The current production journal POST does not accept an idempotency key. If the response is lost, a 409 conflict occurs, or the server returns an ambiguous failure, the draft is locked as `SUBMISSION OUTCOME UNKNOWN`; it must not be retried automatically.
- A successful response must contain both a server journal ID and entry number before the local draft is removed.
- Posting a journal, finalising reports, deleting accounts, deleting journals, and all destructive accounting actions remain online-only.

## Expenses

Expense entries are represented through the existing double-entry journal system, not a second independent expense ledger. The new app must not create an expense row and a journal independently. A future expense form should produce one balanced journal draft with an expense account debit and the appropriate cash/bank/payable credit, then submit through the journal workflow.

## Not yet implemented

This commit adds the safe accounting data/draft foundation only. The full administrator accounting dashboard, expense-entry screen, accountant access policy, journal review/posting screen, and final-report UI remain to be implemented. No new accountant permissions are inferred from the production admin-only API.
