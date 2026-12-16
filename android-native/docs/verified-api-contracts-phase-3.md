# Production API contract review — phase 3

Read-only source reviewed: `backups/cloudflare/wimbrooke-enterprise-api-live-2026-12-11.js` on `native-apk-live-production`.
These are source-verified contracts, not claims that the native Android workflows have already been implemented.

## Branch transfer processing

`POST /api/branch-transfers/:id/receive` and `POST /api/branch-transfers/:id/reject`.
- Only `admin` and `accountant` may process a transfer. Managers and cashiers can create transfers but cannot receive/reject them.
- Accountant may process only transfers whose destination is the accountant's assigned branch. Admin may process any visible transfer.
- Only `IN_TRANSIT` transfers can be processed; repeat processing returns 409.
- Reject requires a reason of 1–500 characters. Rejection restores transferred stock to the source branch; receipt adds stock to the destination branch. Non-stock/internal-use lines do not change stock.
- The state update and transfer status update use revision/status guards. A conflict returns 409 and requires refresh/reconciliation.
- Successful processing records actor and timestamp and returns an OK result.

`POST /api/branch-transfers/:id/archive` is administrator-only and only accepts `RECEIVED` or `REJECTED` transfers. It marks history archived; it is not a stock reversal.

## Purchase order receiving

`POST /api/admin/orders/:id/receive` — admin or manager.
Body: `{ branch, quantity }`.
- Branch must be active; managers may receive only for their assigned branch.
- Order must be `PAID` or `PARTIALLY_RECEIVED`.
- Quantity must be positive and cannot exceed the outstanding quantity.
- The order must resolve to an active stock catalogue item. If not, receiving is rejected with 409; the client must not create an arbitrary catalogue item.
- Receiving increases branch stock and updates received quantity/status. This is a financially and operationally authoritative action and must not be optimistically marked complete offline.

## Document lifecycle

`PATCH /api/documents/:id` — admin, manager, or cashier subject to ownership/scope:
- Cashier can edit only documents they created for their assigned branch.
- Manager can edit only their assigned branch.
- Converted quotations cannot be edited (409).
- Document number must be unique; lines and dates are validated; server recalculates totals and balance due.

`DELETE /api/documents/:id` — admin, manager, or cashier under the same branch/ownership rules. Deletion is permanent and audited. Do not expose a delete action to users who cannot pass those checks.

`POST /api/documents/:id/convert` converts a quotation to an invoice. Only QUOTE documents qualify; ownership and branch scope still apply. Conversion is server-side and must be treated as a one-time operation, not reproduced locally while offline.

## Notifications and read state

`POST /api/notifications/read` records read markers for the authenticated user only.
- `{ all: true }` marks all currently visible notifications read for that user.
- `{ id }` marks one visible notification read.
- Visibility is role-scoped: admin sees all; manager sees relevant branch approvals/stock/orders; accountant sees finance/payroll and relevant branch-transfer activity; cashier sees own activity and their own stock-request approval/rejection outcomes, with specific exclusions.
- Native app must fetch the server-filtered notification list and retain user-specific read state. Never share a read marker across staff accounts or infer that every user should see the same feed.

## Implementation implications

1. Receiving/rejecting transfers belongs to the accountant/admin permission set, not the manager/cashier create-transfer UI.
2. Rejection restores source stock; receipt credits destination stock. Do not perform both operations or apply stock twice after retries.
3. Purchase-order receiving requires an existing stock catalogue link and a server-authoritative quantity check.
4. Document conversion and deletion are server actions with audit consequences; do not queue them as if they had succeeded offline.
5. Notification visibility and read markers are per authenticated user. Keep role filtering on the server authoritative.
6. All guarded state transitions must handle 409 by refreshing current state and presenting the actual server status before the user retries.
