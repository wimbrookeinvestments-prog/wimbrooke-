# Offline purchase orders and supplier payments

## Live behavior verified

- Orders and vouchers are embedded in the branch-specific `/api/pos/state` projection.
- The shared-state PUT route is restricted to administrators and managers and requires the exact current `updatedAt` revision. It replaces multiple branch collections together; the new app must not issue a blind whole-state write just to create an order.
- The current purchase-order UI creates/approves an order locally in the legacy state and then saves shared POS state. There is no dedicated order-create API. Goods receipt is a separate POST that updates stock and accounting journal lines; it has no idempotency key.
- Cashier supplier-payment requests use `POST /api/worker/payment-requests`. It generates a new voucher ID and updates branch state, but accepts no durable idempotency key. A retry after a lost response could create a duplicate request.
- Voucher authorisation/rejection are administrator-only. Authorisation deducts a branch virtual balance, changes voucher/order status and writes a journal entry. These are financial actions and must never be queued for blind offline replay.
- Payment verification requires administrator/manager role and online accounting state. It cannot be simulated offline.
- Credit-receipt payment recording is administrator-only and requires a client request ID; it updates payment history and journal state. Do not queue this from an offline client without verifying durable server-side idempotency.

## New app foundation

- Branch-scoped order and voucher snapshots are cached for read-only offline viewing.
- Managers and administrators can prepare local purchase-order drafts offline. Drafts are not official orders, approvals, stock receipts or payment commitments.
- Cashiers, managers and administrators can prepare local supplier-payment request drafts. Only a cashier can submit through the existing worker payment-request endpoint.
- Cashier supplier-payment submission is explicit and online-only. A pre-submit lock is saved before the network request. Because the live endpoint has no idempotency support, every network/ambiguous failure is locked as `SUBMISSION OUTCOME UNKNOWN` and cannot be blindly retried.
- No offline approval, authorisation, rejection, payment verification, balance deduction, credit payment, goods receipt or stock mutation is enabled.

## Outstanding requirements

- A dedicated order-create API with durable idempotency is required before purchase-order drafts can safely sync.
- Durable idempotency and atomic state mutation are required for supplier-payment requests and goods receipt before automatic replay.
- The new UI still needs to connect the snapshots and draft forms.
- End-to-end tests and API permission tests remain outstanding.

No production API, Worker, Cloudflare resource or D1 record was modified.
