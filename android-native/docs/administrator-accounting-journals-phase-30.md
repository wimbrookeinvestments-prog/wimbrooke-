# Administrator Accounting — journal draft phase 30

## Journal draft entry
- Added a journal draft form to the administrator Ledgers & Accounts screen.
- Supports a selected branch, entry date, USD or ZiG currency, exchange rate, description and 2–20 journal lines.
- Each line selects an active chart-of-accounts record and accepts either a debit or a credit, plus an optional memo.
- Client-side checks require valid date, branch, description, positive exchange rate, non-negative line amounts, one-sided debit/credit per line, and balanced non-zero totals (within 0.005).
- Submits the production contract payload to `POST /api/admin/accounting/journals` with `sourceType: MANUAL`.
- The success message explicitly says the server saved a draft and that it is not posted. The existing posted trial balance remains read-only.

## Offline and safety
- Journal creation is blocked offline; no local draft is represented as a server journal.
- No posting, deletion, or account-balance mutation action was added.
- Server remains authoritative for permissions, account validity, date/branch rules and draft status.
- No production API was called during development and no live financial records were changed.

## Verification boundary
- Source committed to `native-apk-live-production-fresh` and read back for the form, endpoint, payload, balance validation, offline guard and 20-line limit.
- No Gradle compilation, APK build, emulator/device test or runtime API test was performed.
