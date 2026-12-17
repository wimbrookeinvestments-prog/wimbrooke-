# Administrator Accounting & Finance — phase 29

## Chart of accounts
- Added an administrator-only account creation form to the existing Ledgers & Accounts screen.
- Captures account code, account name and one of the server-supported types: ASSET, LIABILITY, EQUITY, INCOME or EXPENSE.
- Validates the documented code/name lengths and sends the request to `POST /api/admin/accounting/accounts`.
- Creation is online-only. The UI does not create a local account or claim success while offline.
- On success, clears the form and refreshes the server-backed chart. Duplicate-code HTTP 409 is explained without retrying automatically.

## Preserved safeguards
- Existing branch scope, account overview, trial balance and recent journal list remain in place.
- Journal creation/posting and destructive account/journal operations are not enabled in this phase.
- Server remains authoritative for permissions, duplicate codes and account rules.
- No production endpoint was called during development; no live accounts or balances were changed.

## Verification boundary
- Source update committed to `native-apk-live-production-fresh`.
- No Gradle compilation, APK build, emulator/device test or runtime API test was performed.
