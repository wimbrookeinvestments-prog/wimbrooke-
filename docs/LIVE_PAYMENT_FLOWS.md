# Live Payment and Virtual Balance Rules

Date inspected: 2026-12-16
Source: deployed production Worker source and read-only production D1 structure inspection.
Scope: payment behavior only. No production writes or deployments.

## Sales and split payments

- A sale stores a `payments` array; each observed payment row has `mode` and `amount`.
- A sale may contain multiple payment rows; preserve split tenders rather than reducing a sale to one payment method.
- Payment mode is carried with the sale and drives balance/accounting behavior.
- Keep original sale currency, exchange rate, subtotal, VAT, total, and base-USD totals.

## Payment modes and virtual balances

Observed live payment modes include:
- `CASH`
- `ECOCASH`
- `BANK / SWIPE`
- `DIRECT DEPOSIT`
- `CREDIT`

The Worker also reads and updates branch-level wallet balances:
- USD balances are stored in `branchWallets[branch][mode]`.
- Non-USD balances are stored separately in `branchWalletsByCurrency[branch][mode]`.
- Top-level `wallets` and `walletsByCurrency` are also present and must not be conflated with branch balances.
- The UI and rebuild must retain balances for every configured payment mode and currency; never replace these maps with a hard-coded subset.

## Supplier payment vouchers

Observed authorization rules in the deployed Worker:
- Accepted voucher modes: CASH, ECOCASH, BANK / SWIPE, DIRECT DEPOSIT.
- Accepted currency inputs include USD and ZWG/ ZIG variants; the Worker normalizes non-USD currency to its ZWG balance bucket.
- Authorization checks the selected branch's wallet balance before paying.
- It reduces the relevant branch wallet balance, marks the voucher paid, records authorizer/payment metadata, and updates a linked purchase order when present.
- It appends a branch journal entry and records an audit event.
- Insufficient balance or missing required accounting setup prevents payment; the operation must not partially post.
- The rebuild must retain the approval/authorization boundary and branch ownership.

## Credit receipt collection

Observed credit receipt payment behavior:
- A credit receipt must contain a CREDIT payment component.
- The customer record linked to the sale must exist in the sale's branch.
- Collection cannot exceed the outstanding credit amount.
- The customer debtor balance must be sufficient; if not, no payment is recorded.
- Payment history is stored on the sale with a request ID, amount, mode, currency, timestamp, and receiving user.
- The receipt's paid amount, remaining balance, and payment status are updated.
- Customer balance and the corresponding branch wallet are updated.
- A branch accounting journal entry is posted using configured accounting accounts; the source maps CASH, ECOCASH, BANK / SWIPE and other accepted collection modes to accounting account codes.
- Duplicate request IDs return the previously recorded payment rather than posting twice.
- Preserve this history and idempotency in offline queue replay.

## Offline requirements for the rebuild

1. Cash sale creation may be queued offline with a stable idempotency key; do not duplicate on retry.
2. Cash payments can be recorded as locally pending sales and reconciled on reconnect.
3. Offline ECOCASH, bank/swipe and direct-deposit sale tenders must remain explicitly pending verification until an authorised online verification action confirms them.
4. Do not mark an electronic payment as verified simply because its sale synced successfully.
5. Keep payment verification separate from sale synchronization; preserve reviewer identity, timestamp, status and audit history.
6. Offline credit collection must not be treated as a confirmed debtor-balance reduction unless the server confirms the matching request. If queued locally, show pending status and reconcile safely.
7. Branch balances and currency buckets must remain separated. Never allow one branch's offline wallet state to overwrite another branch's balances.
8. Every wallet adjustment must be idempotent and transactionally tied to its source sale, voucher or credit receipt.

## Limits

- This is a source-code behavior inventory, not an independent payment gateway test.
- The live payment mode list above is observed in current state/source; keep mode configuration extensible.
- No live payment records, balances, customer details, or supplier details were copied into this document.
- No production Worker, D1 row, account, or configuration was changed.
