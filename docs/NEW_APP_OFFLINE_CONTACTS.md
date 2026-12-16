# Offline customer and supplier directory contract

## Current production data contract

The legacy `GET /api/pos/state` response provides customers from `branchCustomers[assignedBranch]` to cashier/worker accounts. The customer array is branch-scoped. The same worker projection explicitly returns `suppliers: []`, so a cashier must not be given a supplier directory by reading another branch or bypassing the API projection.

Authorised management responses include the supplier data in the shared POS state projection. The inspected Worker does not expose standalone customer or supplier CRUD routes. The state write route is restricted to admin and manager roles and uses an `expectedUpdatedAt` optimistic concurrency check.

## New app behavior

- Cache customer and supplier directory snapshots separately in IndexedDB, scoped by user ID and assigned branch.
- Persist only directory fields: IDs, names, phone, email, and supplier address. Do not copy balances, banking information, credentials, or unrelated record payload fields into this directory cache.
- Offline directory search reads only the signed-in user's cached snapshot.
- A cashier sees only customers returned for their assigned branch. The supplier directory is explicitly unavailable to the cashier role because the server projection returns no supplier records.
- A customer entered during an offline cashier sale travels with the existing provisional sale payload. The existing idempotent sale sync creates/updates the branch customer server-side; after a confirmed sale, the new app reloads the branch workspace and refreshes the customer directory.
- Directory lists are read-only. The new app does not pretend that an offline customer/supplier edit has been synchronized.
- Supplier create/edit/delete is not implemented in this phase. It requires the authorised management workflow and a safe merge strategy for the shared POS state revision. Do not issue an unguarded full-state PUT from a cashier or overwrite newer records.

## Remaining work

Implement dedicated management screens for customer and supplier CRUD only after mapping the live UI validation, branch rules, audit behavior, and optimistic revision handling. If server endpoints are added, support per-record mutation or an atomic idempotent operation rather than retrying a whole stale shared-state snapshot. Keep offline edits as drafts until the server can deduplicate and safely reconcile them.
