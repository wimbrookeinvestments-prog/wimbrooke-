# Verified Worker API contracts (phase 1)

Source inspected read-only: `backups/cloudflare/wimbrooke-enterprise-api-live-2026-12-11.js` on `native-apk-live-production`.

This document records contracts visible in the existing Worker implementation. It is not permission to alter the Worker. The Android client must call the production origin only for real user operations and must never run destructive test requests against production.

## Common transport

- JSON request/response bodies.
- Authenticated calls use `Authorization: Bearer <token>`.
- Handle non-2xx responses by parsing the JSON `error` field when present.
- Preserve server status codes, especially 401, 403, 409 and 429; do not convert authorization/conflict failures into generic network errors.

## Authentication

### `POST /api/auth/login`

Request:
```json
{ "identifier": "username-or-email", "password": "..." }
```

Success (201 not used; normal success response):
- `token`: opaque bearer token
- `user`: `{ id, username, email, fullName, role, title, branch }`
- `workspace`: optional `{ state, updatedAt }` when POS state exists and a valid branch workspace can be projected.

Roles observed: `admin`, `manager`, `accountant`, `worker` (cashier).

Failure cases include 400 invalid request/empty credentials, 401 invalid login, 429 rate limit. The Worker limits failed attempts by identity and IP over a 15-minute window.

Important session detail: the current Worker creates a session expiring after 604800 seconds (7 days). This is a production contract and does not equal indefinite sign-in until explicit sign-out. The native client must not pretend otherwise. A longer-lived session requires a separately approved production backend change; this native project will not change it.

### `GET /api/auth/me`

Bearer-authenticated. Returns `{ user: { id, username, email, fullName, role, title, branch } }`. If invalid/expired, returns 401 and `{ user: null }`.

### `POST /api/auth/logout`

Deletes the current session using the bearer token (or cookie fallback) and returns `{ ok: true }`. Native sign-out must clear its local token and offline session material only after this operation is handled safely.

## POS shared state

### `GET /api/pos/state`

Authenticated for all signed-in roles. Returns `{ state, updatedAt, user }` for the permitted projection.

- Cashier (`worker`) is server-scoped to the assigned branch. The Worker verifies that the branch is still active and returns branch-specific stock, wallets, customers, journal, receipt settings, own vouchers, with no shared sales/cart/employee/order/supplier/asset data.
- Admin/manager receive the broader projected POS state, with the selected active branch data.
- Never add a branch selector to the cashier workflow.

### `PUT /api/pos/state`

Only `admin` and `manager`. Request includes `{ state, expectedUpdatedAt }`. Server checks the revision and returns 409 if another device changed the data. It also merges branch-specific stock/wallet/customer/journal/order/voucher/employee fields rather than accepting an unrestricted replacement.

Native client requirements:
- Keep the server revision alongside the local snapshot.
- On 409, fetch latest state and present/reconcile changes; never silently retry an old full-state overwrite.
- Cashier must not call this endpoint to commit a sale or overwrite shared POS data.

### `GET|PUT /api/state`

Legacy application state for authenticated non-cashier roles. Cashier receives 403. PUT requires a state object and has a 2 MB serialized size limit. Non-admin/non-manager roles are restricted to a limited set of fields by the Worker. Treat this separately from `/api/pos/state`; do not conflate the schemas.

## Cashier sales

### `GET /api/cashier/sales`

Cashier only. Returns `{ sales }` filtered to the authenticated cashier's own sales and assigned branch (up to 250).

### `POST /api/cashier/sales`

Cashier only and requires an assigned active branch.

Request must contain:
- `lines`: 1–100 line objects with item `id` and positive `qty`
- `payments`: 1–2 payment objects `{ mode, amount }`
- `currency`: `USD` or `ZiG`
- Optional customer details and `clientRequestId` (or `Idempotency-Key` header)

Server validates item availability, saleability, stock, prices, currency/exchange rate, payment totals and customer name for credit. Allowed payment modes observed in this route: `CASH`, `ECOCASH`, `BANK / SWIPE`, `DIRECT DEPOSIT`, `CREDIT`. Payment legs must equal the sale total. Server uses assigned cashier branch, not a client-selected branch.

Idempotency: stable `clientRequestId` (8–120 chars) is supported. Replays by the same cashier return the stored sale as a duplicate; another cashier cannot reuse that request ID. Native offline queue must generate and persist a stable unique ID before first send and reuse it for every retry.

Offline safety:
- Do not create a locally “verified” Ecocash/bank/deposit payment. The server's accepted sale contract does not mean an external payment has been independently verified.
- Do not decrement authoritative shared stock or wallets on device as if committed. Mark local transactions pending until server confirmation.
- Preserve receipt details locally for pending/offline work, clearly distinguish pending from confirmed, and only mark confirmed after the Worker accepts the idempotent request.

## Staff administration

### `GET /api/admin/staff`

Admin only. Returns `{ staff: [...] }`; rows include `id, username, email, full_name, role, title, active, branch, created_at, updated_at`.

### `POST /api/admin/staff`

Admin only. Request fields: `username, fullName, password, role, branch`, optional `email`. Roles accepted: `worker, manager, accountant, admin`. Username format is 3–32 lowercase letters/digits/dot/underscore/hyphen. Branch is required. Success returns `{ ok, staff }` (201).

### `PUT /api/admin/staff/:id`

Admin only. Supports changing `role, active, branch, fullName, password`. Last active admin cannot be disabled/demoted. Disabling staff revokes their sessions.

### `DELETE /api/admin/staff/:id`

Admin only. Permanently deletes staff account and sessions; cannot delete self or last active administrator. History is retained. This confirms the intended permanent-delete semantics in the current Worker.

### `GET /api/admin/activity`

Admin only. Returns `{ activities }` (up to 200).

## Branch transfers

### `GET /api/branch-transfers`

Any authenticated role. Admin sees all non-archived transfers; other users see only transfers where their assigned branch is source or destination.

### `POST /api/branch-transfers`

Allowed roles: admin, manager, worker. Further body validation and branch-specific rules are enforced in the Worker. Native UI must not assume that client-provided branch names grant access.

## Documents

### `GET|POST /api/documents`

Allowed roles: admin, manager, worker. Requires an authenticated user and a valid active branch. Worker is restricted to their assigned branch and document ownership for certain actions; manager is branch-scoped. Document numbers are allocated server-side. Never generate authoritative invoice/quotation numbers offline; local drafts must remain clearly marked as drafts until accepted by the Worker.

## Accounting

### `GET /api/admin/accounting/bootstrap?branch=ALL|<branch>`

Admin only. Returns `accounts, journals, branches, trialBalance, summary`. Branch must be ALL or a valid branch.

### `POST /api/admin/accounting/accounts`

Admin only. Request includes `code, name, accountType`; further validation and duplicate handling are performed by the Worker.

## Notifications

### `GET /api/notifications`

Authenticated. Supports a `filter` query parameter (default `all`). Returns notification items derived from audit events and per-user read markers. Native client must preserve user-specific read state and must not broadcast one user's notifications to another.

## Implementation notes / open verification

- Full handler review remains in progress for stock-request actions, transfer creation/approval, documents update/delete/convert, vouchers/orders, payroll, accounting journal posting and report exports.
- The source has a separate native bridge/offline implementation hook in its web client. Its complete queue, encryption and sync semantics still need to be traced before adopting or replacing them.
- Do not use GET endpoints with state-changing side effects as harmless probes: several handlers create tables/indexes on demand. No production endpoint was invoked during this source review.
