# Remaining API and Permission Map

Date inspected: 2026-12-16
Source: active deployed Worker `wimbrooke-enterprise-api` source. Read-only inspection.
Target: isolated rebuild branch `rebuild/wimbrooke-next`.

## POS state access boundary

- `GET /api/pos/state` requires an authenticated session.
- Cashier/worker responses are projected to the user's assigned branch. The response filters active catalogue items and projects that branch's stock, customers, journal, receipt settings and own pending vouchers. Cashier response deliberately excludes global sales, cart, employees, orders, suppliers and assets.
- Admin/manager responses project the selected branch's stock, wallets, customers, journal, orders, vouchers and employees, while retaining broader state for permitted work.
- `PUT /api/pos/state` is restricted to admin and manager; cashier cannot overwrite shared state.
- Shared-state updates use `expectedUpdatedAt` optimistic concurrency. A mismatch returns conflict rather than overwriting newer work.
- Admin branch revision endpoint is `GET /api/pos/revision?branch=...`.

## Confirmed route groups and permissions

| Area | Routes / actions | Observed boundary |
|---|---|---|
| Authentication | `POST /api/auth/login`, `GET /api/auth/me`, `POST /api/auth/logout` | Session-based |
| Staff administration | `GET/POST /api/admin/staff`, `PUT/DELETE /api/admin/staff/:id` | Admin |
| Activity | `GET /api/admin/activity` | Admin |
| Cashier stock requests | `GET/POST /api/cashier/stock-requests` | Assigned cashier |
| Stock request administration | `GET /api/admin/stock-requests`, `PATCH/DELETE /api/admin/stock-requests/:id` | Admin; manager constrained to own branch |
| Supplier payment request | `POST /api/worker/payment-requests` | Worker assigned to branch; creates pending authorization voucher |
| Voucher rejection/authorization | `POST /api/admin/vouchers/:id/reject`, `/authorize` | Admin |
| Order receiving | `POST /api/admin/orders/:id/receive` | Admin or manager; branch-scoped |
| Sales | `GET/POST /api/cashier/sales` | Cashier sale path; idempotency required |
| Exchange rate | `POST /api/admin/pos/exchange-rate` | Admin |
| Credit receipt payment | `POST /api/admin/credit-receipts/:id/payment` | Admin; request ID prevents duplicate posting |
| Pending payment verification | `GET/POST /api/admin/pending-payment-verifications...` | Admin-side authorization/verification |
| Receipt actions | `POST /api/cashier/receipts/:id...` | Authenticated cashier receipt actions, validated server-side |
| Branch transfers | `GET/POST /api/branch-transfers`, `POST /api/branch-transfers/:id/receive|reject|archive` | Branch and role checks |
| Accounting | `/api/admin/accounting/*` | Admin-only endpoints observed |
| Documents | `GET/POST /api/documents`, `PATCH/DELETE /api/documents/:id`, `POST /api/documents/:id/convert` | Authenticated with role/branch checks |
| Document configuration | `GET /api/admin/document-settings` | Admin |
| Notifications | `POST /api/notifications/device-token`, `GET /api/notifications`, `POST /api/notifications/read` | Session and role/category/branch audience filtering |

## Other module behavior to preserve

- Stock requests are distinct from branch transfers and supplier payment vouchers.
- Supplier payment requests created by cashiers become `PENDING_AUTHORIZATION` vouchers in their assigned branch; administrator authorization/rejection is a separate action.
- Voucher authorization checks branch virtual balance, updates linked purchase-order status where present, writes branch journal entry and audit event.
- Branch transfer state is relational in `branch_transfers`, with branch stock effects reflected in POS state. Preserve reserved/in-transit/received/rejected state transitions and audit history.
- Accounting includes relational accounts, journals, journal lines, trial balance, final reports and settings; it is not merely the POS `branchJournal` array.
- Documents have branch-specific settings/counters and conversion actions; preserve document numbering and branch ownership.
- Notifications are filtered server-side. Do not rely on UI hiding as authorization.

## Known unresolved permission/schema checks

1. Staff schema role constraint previously appeared to permit admin/manager/worker while the deployed Worker creates accountant users. Confirm migrations and deployed staff writes before defining a new role enum.
2. Accountant UI and notification scope are known, but a full accountant-specific API permission map has not yet been proven. Do not grant accountant access to admin-only endpoints by assumption.
3. Some parameterized receipt, voucher and verification routes use prefix/suffix matching. Inspect every action's exact method, validation, role check and audit behavior before implementing.
4. Payroll, customer, supplier and general reports screens include client-side state. Their complete write/read APIs and role rules still require a dedicated pass.

## Rebuild implementation rules

- Recreate permissions on the server/API, not only in navigation.
- Resolve branch from the authenticated account for cashiers; do not offer branch selection to cashiers.
- Admin retains cross-branch administration and explicit branch selection.
- Manager remains branch-scoped.
- Keep accountant a separate role and dashboard; do not place accountant dashboard inside admin dashboard.
- Keep every destructive operation auditable; permanent staff deletion must preserve last-admin and current-session protections.
- Offline queues must store owner, branch, action, stable request ID and pending status. Replay must re-check server authorization and branch scope.
- A 401/403 must not be disguised as a network/offline success.
- Treat this as source inspection, not end-to-end validation. No production code, database rows or configuration were changed.
