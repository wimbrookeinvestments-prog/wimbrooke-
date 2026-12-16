# Live Wimbrooke Baseline — Database Structure

Inspection date: 2026-12-16

## Source and safety
- Reference database: Cloudflare D1 database `wimbrooke_enterprise`.
- This inspection used read-only metadata queries only; no rows were changed.
- No business records or personal data were copied into this repository.
- Production database remains the source of truth until a separately approved migration.

## Observed schema
The database exposes 22 application tables (plus Cloudflare's internal `_cf_KV` table):

- **Identity and access:** `staff`, `sessions`, `login_attempts`, `device_tokens`
- **Shared application state:** `app_records`, `app_settings`, `schema_migrations`
- **Audit and notifications:** `audit_logs`, `notification_reads`
- **Inventory and branch operations:** `stock_requests`, `branch_transfers`, `branch_transfer_archives`
- **Accounting:** `accounting_accounts`, `accounting_journals`, `accounting_journal_lines`, `accounting_final_reports`, `accounting_settings`
- **Documents and receipts:** `business_documents`, `document_counters`, `document_branch_settings`, `document_branch_banking`, `receipt_number_sequence`

## Important design observations
- Much of the application domain is stored in `app_records` as JSON payloads keyed by `(record_type, record_id)`. The rebuild must inventory every record type and its validation/permission rules from the deployed Worker before designing replacements.
- `app_settings` stores JSON settings.
- Accounting has relational tables with explicit account, journal, and journal-line relationships. Journal lines restrict deletion of referenced accounts/journals.
- Staff roles in the database schema are constrained to `admin`, `manager`, and `worker`. The user-facing Accountant/Cashier experiences therefore need to be mapped from deployed application logic and staff metadata, not assumed to be separate database role enum values.
- Sessions reference staff and cascade on staff deletion. Authentication and permanent-delete behaviour must be preserved deliberately.
- Branch transfers and business documents have explicit status and audit metadata.

## Required next baseline checks
1. Extract the deployed Worker's full `app_records` record-type catalogue and each record's read/write routes.
2. Map role/branch authorization rules for every API route.
3. Map offline-capable entities, local persistence, sync identifiers, idempotency, and conflict behaviour.
4. Record receipt generation/printing paths and payment verification states.
5. Build a clean development schema from documented migrations, using synthetic fixtures only; never clone production rows.

## Rebuild rule
Do not replace the JSON record store or normalize it into new tables until all record types, cross-record relationships, route contracts, and compatibility requirements have been captured and tested.
