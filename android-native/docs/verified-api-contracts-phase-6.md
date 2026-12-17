# Verified production API contracts — phase 6

Read-only source review of `backups/cloudflare/wimbrooke-enterprise-api-live-2026-12-11.js` on the reference branch `native-apk-live-production`. No production endpoint was called and no live data was changed.

## Administrator staff management

All routes below require a valid session and role `admin`; other roles receive 403.

- `GET /api/admin/staff` returns `{ staff: [...] }`, with id, username, email, full_name, role, title, active, branch, created_at and updated_at.
- `POST /api/admin/staff` accepts `fullName, username, email?, password, role, branch`. Username is normalized lowercase and must match 3–32 characters from letters, digits, dot, underscore or hyphen. Full name is 2–100 chars, password non-empty and at most 4096 chars, branch required and at most 100 chars. Roles: worker, manager, accountant, admin. Success is 201; duplicate username/email returns 409. The server sets the role title and creates an audit event.
- `PUT /api/admin/staff/:id` supports role, active, branch, fullName and password. Role and active values are validated; branch and full name are bounded. Password is re-hashed by the server. Disabling a staff member revokes their sessions. The last active administrator cannot be disabled or demoted (409).
- `DELETE /api/admin/staff/:id` permanently deletes the staff login and revokes sessions, but retains financial transactions and audit history. An administrator cannot delete their own signed-in account; the last active administrator cannot be deleted.
- `GET /api/admin/activity` returns up to 200 newest audit records, including actor, action, record type/id, details, timestamp, full name and branch. Admin only.

Native implementation requirements:
1. Never display staff or activity as editable/authoritative when the server list has not loaded.
2. Keep create, update, password reset and permanent deletion behind administrator-only UI and preserve server error codes/messages.
3. Confirm permanent deletion clearly; explain that login is deleted while historical financial/audit records remain.
4. Never allow the last active administrator to be disabled, demoted or deleted, even if the UI offers the action; the server remains authoritative.
5. Do not cache passwords. Refresh the staff list after a successful mutation.

## Accounting

The accounting endpoints reviewed in this phase are administrator-only. They must not be reused by Accountant Reports & Analytics.

- `GET /api/admin/accounting/bootstrap?branch=ALL|<branch>` returns accounts, up to 60 recent journals, branches, posted-journal trial-balance rows and summary counts. A non-ALL branch must be active.
- `POST /api/admin/accounting/accounts` creates an account with code, name and accountType. Types: ASSET, LIABILITY, EQUITY, INCOME, EXPENSE. Code must be 2–20 alphanumeric/hyphen characters; name 2–100 chars. Duplicate codes return 409.
- `PATCH /api/admin/accounting/accounts/:id` supports name and active state. An account with journal history cannot be deactivated (409).
- `DELETE /api/admin/accounting/accounts/:id` protects system accounts/core codes and refuses deletion if journal history exists (409).
- `POST /api/admin/accounting/journals` creates a DRAFT journal. Requires YYYY-MM-DD date, 3–300 char description, valid active branch, USD or ZiG, positive exchange rate, MANUAL or OPENING_BALANCE source, and 2–50 lines. Each line must have exactly one positive debit or credit; total debits and credits must balance within 0.005. Opening balances may use only asset, liability and equity accounts.
- `POST /api/admin/accounting/journals/:id/post` is a separate administrator action. Only a valid DRAFT can post. The server rechecks active accounts, at least two lines, balance, and duplicate opening-balance protection. Never treat saving a draft as posting.
- `DELETE /api/admin/accounting/journals/:id` and `DELETE /api/admin/accounting/journals?branch=...` permanently delete journal rows/lines. These are destructive operations and must not be exposed casually or triggered offline.
- `GET /api/admin/accounting/reports?branch=...&from=YYYY-MM-DD&to=YYYY-MM-DD` returns summaries from POSTED journals only. This is distinct from the standard read-only branch Reports & Analytics screen.

## Safety and implementation boundary

- Preserve 401/403/404/409 responses and server error text; refresh and reconcile on conflicts.
- No staff, financial, account, journal or audit mutation may be queued as an offline success.
- A native screen must not be marked complete merely because its menu entry exists.
- This review did not inspect every payroll, order, voucher or final-report sub-route; those remain separate work.
- No production API calls, writes, APK builds, compilation or device tests were performed.
