# Native parity phase 7 — cashier checkout and receipt contract

Reference: read-only production source backup `backups/cloudflare/wimbrooke-enterprise-api-live-2026-12-11.js` on the legacy reference branch. This records source-observed behavior; it does not claim native implementation is complete.

## Production checkout requirements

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

## Native source progress (not build-verified)

- [x] Native cashier checkout form added to the POS screen.
- [x] All five production payment modes added; split mode excludes CREDIT.
- [x] USD/ZiG conversion uses the exchange rate returned by POS state.
- [x] Customer name, phone and address fields added; credit requires a name.
- [x] Sale request posts to `/api/cashier/sales` with a generated request ID in both `clientRequestId` and `Idempotency-Key`.
- [x] Sale totals are rounded per line to cents to match server calculation; authoritative stock is refreshed after server acceptance.
- [x] Checkout is restricted to cashier role; admin/manager checkout is not yet connected.
- [ ] Persist the pending sale payload and request ID across app restarts; current request ID is only held in screen state.
- [ ] Build/compile and test the checkout against a safe test environment. No build has been run.
- [ ] Offline pending-sale outbox and safe synchronization; do not treat pending electronic payments as paid.
- [ ] Full official receipt rendering, print/share/PDF export, and separate transaction PDF dashboard.
- [ ] Void/edit/reprint controls with correct online/role guards.
- [ ] Refresh and reconcile all relevant cashier history, customer balances and payment balances after server acceptance.
- [ ] Preserve original receipt branding, TIN, full field order, print widths and auto-print settings.

No production API was called as part of this source inspection or implementation. No APK build was started.
