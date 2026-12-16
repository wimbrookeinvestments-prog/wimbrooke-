# Offline operation submission and idempotency contract

## Current production API findings

The currently inspected Worker endpoints do not accept or enforce an idempotency key:

- `POST /api/cashier/stock-requests` creates a new `STK-...` row for each request.
- `POST /api/worker/payment-requests` generates a new `PV-...` voucher ID and updates the shared `pos_state` JSON record using an optimistic `updated_at` check.
- `POST /api/branch-transfers` generates a new `TR-...` ID and deducts source-branch stock as part of submission. The response is returned only after the stock update and transfer row are written.

A client-side retry after a lost response can therefore create duplicate stock/payment requests or a second stock movement. An HTTP 409 from the optimistic state update is a known rejection; a network failure after sending is an unknown outcome.

## Client safety behavior

The new app persists a submission marker before sending any operation:

1. Persist `SUBMITTING — CHECK REQUIRED` before the network request.
2. On a network failure or missing confirmed record ID, persist `SUBMISSION OUTCOME UNKNOWN`.
3. Disable further submission for either locked state.
4. Require a human/management check against the server history before any manual recovery.
5. Remove a draft only after the API returns the expected server-created record ID.

A persisted `SUBMITTING` state after app closure is treated as uncertain, not as permission to retry. This deliberately favors avoiding duplicate financial or inventory actions over silently replaying them.

## Required server-side idempotency before automatic replay

Each offline-created operation must have a stable client-generated UUID, e.g. `clientRequestId`, retained across retries. The server must:

- Require and validate the key for these create endpoints.
- Scope uniqueness to authenticated staff and operation type.
- Store a canonical request hash and the final response/record ID.
- Return the original response when the same key and same payload are replayed.
- Reject reuse of a key with a different payload.
- Atomically commit the idempotency record with the business mutation.
- Ensure concurrent duplicate requests cannot both perform the mutation.
- Retain idempotency records for at least the maximum offline retry window and never expire them while the associated business record remains relevant.

Suggested unique scope: `(staff_id, operation_type, client_request_id)`. A duplicate-key race should read and return the committed original response, not rerun the operation.

## Per-operation atomicity

- Stock request: idempotency record and `stock_requests` insert must commit together.
- Supplier payment request: idempotency record, voucher addition to `pos_state`, optimistic revision update, and audit record must commit together.
- Branch transfer: idempotency record, source stock deduction, transfer row, and audit/low-stock records must commit together. A replay must return the original transfer and must never deduct stock again.

The new app must not automatically replay these operations until these server guarantees are implemented and verified. Do not alter the live Worker or production D1 as part of this branch-only rebuild.
