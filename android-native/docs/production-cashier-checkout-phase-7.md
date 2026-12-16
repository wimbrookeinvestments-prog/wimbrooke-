# Native parity phase 7 — cashier checkout and receipt contract

Reference: read-only production source backup `backups/cloudflare/wimbrooke-enterprise-api-live-2026-12-11.js` on the legacy reference branch. This records source-observed behavior; it does not claim native implementation is complete.

## Checkout screen

- Heading: **Payment Confirmation**; shows total and company TIN.
- Cashier customer fields: customer name (max 120), optional phone (max 40), optional address (max 500).
- Receipt currency choices: USD and ZiG. ZiG conversion uses administrator `exchangeRateZiGPerUSD`; the rate is shown and saved on the receipt.
- Primary payment mode includes all five production modes: `CASH`, `ECOCASH`, `BANK / SWIPE`, `DIRECT DEPOSIT`, `CREDIT`.
- Optional split payment has one secondary mode and amount. The secondary list excludes CREDIT. Primary amount is automatically the remaining balance. Both legs must sum exactly to the receipt currency total (cent precision).
- Button: **Verify Payment & Print Receipt**.
- Credit sale requires a customer name; otherwise the default is Walk-in Customer.
- Cashier submission sends `lines: [{id, qty}]`, `payments: [{mode, amount}]`, `customerName`, `customerPhone`, `customerAddress`, `currency`, and `docType: "CASH RECEIPT"` to `POST /api/cashier/sales`.
- Server validates cashier role/assigned branch, active saleable catalogue items, price and stock, currency/rate, supported payment modes, and exact payment total. It allocates the official receipt number and applies authoritative stock, branch wallet, customer credit, journal, and sale updates.
- Endpoint supports up to 100 lines and two payment legs. Stable client idempotency is supported by `clientRequestId` or `Idempotency-Key` (8–120 characters). Native implementation must persist one stable request ID per pending sale and reuse it on retry.
- Success response contains `sale` and can return `duplicate: true` for an idempotent retry. Refresh branch POS state after success; do not locally decrement authoritative stock or wallet balances before server acceptance.
- Production explicitly blocks cashier checkout while offline unless the native offline bridge is available. Reprinting is disabled offline. Native offline behavior must distinguish a locally saved pending sale from a server-accepted/paid sale; never show unverified payment as completed or print an official receipt before acceptance.

## Receipt and cashier history

- Receipt includes official server ID, date, customer, branch, line item name/quantity/unit/unit price/line total, currency, total, cashier and payment legs.
- Cashier history is scoped to the signed-in cashier by the API. Voided sales are excluded from sales totals. Receipt reprint calls `POST /api/cashier/receipts/{id}/reprint` and is online-only; it returns the authoritative sale after server-side ownership checks and audit logging.
- Cashier history includes separate **Sales Transactions** and **Cashier Transaction PDFs** views, a New Sale shortcut, refresh, and PDF export history. Native implementation must preserve these distinct views and export periods/actions rather than collapsing them into one history list.
- Production supports cashier receipt void/edit flows with server authorization, stock/balance reversal and audit effects. These are not safe offline actions. Preserve server constraints, including one-time sale edit limits.

## Native implementation checklist

- [ ] Full checkout form and exact validation above.
- [ ] All five payment modes and two-leg split payment.
- [ ] USD/ZiG conversion and rate snapshot.
- [ ] Customer details and credit-name validation.
- [ ] Persisted stable idempotency key and retry-safe outbox.
- [ ] Server-accepted sale response and receipt rendering.
- [ ] Offline pending state distinct from accepted/paid.
- [ ] Receipt printing/share/PDF and separate transaction PDF dashboard.
- [ ] Void/edit/reprint controls with correct online/role guards.
- [ ] Reconcile authoritative catalogue/stock/wallet/history after acceptance.
