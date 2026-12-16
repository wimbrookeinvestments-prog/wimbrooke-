# Offline Business Modules: Safe Extension Plan

## Current state
The new app has a branch-scoped IndexedDB snapshot and a durable outbox. The cashier-sale adapter is the only business-write adapter currently implemented. The generic sync runner deliberately leaves unknown command types queued; it never guesses an API route.

## Module behavior found in the legacy production client
- Cashier stock requests: the list is cached for offline viewing. New requests are posted to `POST /api/cashier/stock-requests`.
- Supplier payment requests: cashier submits to `POST /api/worker/payment-requests`; this creates a pending authorization voucher and is a financial action.
- Branch transfers: history can be cached for offline viewing. Creating, receiving, rejecting, and archiving transfers use separate authenticated actions.
- Quotations and invoices: the document list is cached for offline viewing; creation and edits use `/api/documents`.
- Notifications: notification items are cached; read-state changes are queued locally and replayed through `POST /api/notifications/read`.

## Safety rules before replaying writes
1. Read-only snapshots can be shown offline with a clear last-updated time.
2. A financial, stock, document-number, transfer, or approval mutation must not be optimistically presented as server-complete.
3. Each queued mutation needs a stable client request ID that the server persists and checks for duplicates, or a documented idempotent operation. The inspected legacy handlers do not establish that guarantee for every module.
4. If the server has no idempotency protection, retain the draft locally as **Needs online submission** and require an online confirmation step; do not automatically replay it and risk duplicate vouchers, transfers, documents, or stock movements.
5. Server-side role, branch, and approval checks remain authoritative when the device reconnects.

## Next implementation order
1. Offline notification read-state queue (idempotent, user-scoped).
2. Read-only cached module snapshots for stock requests, transfers, documents, orders, and reports, with visible freshness labels.
3. Local drafts for stock requests, supplier payment requests, quotations/invoices, and branch transfers.
4. Add server idempotency keys and conflict responses for each mutation before enabling automatic replay.
5. Add integration tests for reconnect, duplicate retry, changed branch assignment, expired session, and concurrent updates.

## Important limitation
This plan is based on source inspection of the legacy client and Worker snapshot. It is not proof that all module flows have been implemented or tested in the new app. No legacy production records or endpoints were changed.
