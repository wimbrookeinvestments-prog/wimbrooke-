# Offline operation submission and idempotency contract

## Rebuild branch implementation status

On `rebuild/wimbrooke-next`, all three create endpoints now support server-side idempotency when the request includes a valid `Idempotency-Key` header:

- `POST /api/cashier/stock-requests`: key and stock-request row are committed together.
- `POST /api/worker/payment-requests`: key, voucher update, optimistic `pos_state` revision, and audit row are committed together.
- `POST /api/branch-transfers`: key, source-stock deduction, transfer row, and low-stock audit rows are committed together.

Keys are scoped to authenticated staff and operation type. A repeated key with the same canonical request hash returns the stored response; a repeated key with different details returns HTTP 409. The payment and transfer batches gate their state updates on the idempotency reservation and the expected prior `updated_at` revision.

For backward compatibility, requests without the header still follow the legacy path and are not protected against duplicate submission. The rebuilt app sends stable keys for these operations. This is branch-only work; it has not been deployed to the live Worker or production D1.

A network failure after sending is still an unknown outcome. The client must retain its submission marker and reconcile using the same key; it must not generate a new key or blindly create another operation.

## Client safety behavior

The new app persists a submission marker before sending any operation:

1. Persist `SUBMITTING — CHECK REQUIRED` before the network request.
2. On a network failure or missing confirmed record ID, persist `SUBMISSION OUTCOME UNKNOWN`.
3. Disable further submission for either locked state.
4. Require a human/management check against the server history before any manual recovery.
5. Remove a draft only after the API returns the expected server-created record ID.

A persisted `SUBMITTING` state after app closure is treated as uncertain, not as permission to retry. This deliberately favors avoiding duplicate financial or inventory actions over silently replaying them.

## Idempotency requirements and remaining rollout checks

Each offline-created operation must have a stable client-generated UUID, e.g. `clientRequestId`, retained across retries. The server implementation now supports this contract when the header is present. Before enabling automatic replay, verify that every deployed client sends the same stable key and that the production Worker has the matching endpoint changes. The server must:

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

On this rebuild branch, the app now automatically syncs these operation drafts after sign-in and when connectivity returns. It retries uncertain outcomes only with the original stable idempotency key, serializes submissions within the page, stops after an unresolved network/server outcome, and retains the draft until the server returns its expected record ID. A rejected/conflicting request is marked for review rather than silently retried. The live Worker and production D1 remain unchanged; automatic sync becomes active for users only after the matching app and Worker versions are deployed together and end-to-end verified.
