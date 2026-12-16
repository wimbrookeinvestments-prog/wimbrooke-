# Offline stock requests and branch transfers

## Read-only history
- Cashier stock-request history is fetched from `GET /api/cashier/stock-requests` and cached per signed-in user and assigned branch.
- Branch-transfer history is fetched from `GET /api/branch-transfers` and cached per signed-in user and branch scope.
- Offline views are explicitly sourced from the last saved device copy.

## Drafts
- Cashiers can create local stock-request drafts using the exact legacy request fields: `itemName`, `quantity`, `unit`, `priority`, and `reason`.
- Authorized admin, manager, or worker roles can create local branch-transfer drafts with `fromBranch`, `toBranch`, and item lines (`itemId`, `quantity`). Managers and workers are restricted to their assigned source branch.
- Drafts are stored under the signed-in user's local key and are not shown as server-approved or submitted.

## Submission and sync safety
The inspected legacy handlers generate server-side IDs and perform stock/branch mutations without accepting a client idempotency key. Therefore these drafts are **not automatically replayed**. The user must explicitly submit while online; the draft is deleted only after the API returns a confirmed request/transfer ID. Server role, branch, stock, and approval validation remain authoritative.

## Known limitations
- Local draft creation and the cache service are implemented, but UI wiring and end-to-end tests remain outstanding.
- Supplier payment requests are intentionally excluded because they create financial vouchers and require the same server-side idempotency work.
