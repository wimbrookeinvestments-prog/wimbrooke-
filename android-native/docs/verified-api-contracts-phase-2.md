# Production API contract review — phase 2

Source reviewed read-only: `backups/cloudflare/wimbrooke-enterprise-api-live-2026-12-11.js` on `native-apk-live-production`.
This document records only contracts directly verified in that source. It does not imply these workflows are implemented in the Android app yet.

## Stock requests

### Cashier creates a request
`POST /api/cashier/stock-requests` — role `worker` with an assigned branch only.
JSON body: `{ itemName, quantity, unit, priority, reason }`.
- itemName: trimmed, 2–120 chars
- quantity: finite, greater than 0, at most 1,000,000
- unit: non-empty, at most 30 chars (defaults to `each`)
- priority: `NORMAL`, `HIGH`, or `URGENT`
- reason: optional, at most 500 chars
The server assigns the branch and requester from the authenticated session; the client must not submit a branch as authority. Returns 201 with `{ ok, request: { id, branch, item_name, quantity, unit, priority, status } }`.

### Cashier reads own/branch requests
`GET /api/cashier/stock-requests` — cashier only; response `{ requests: [...] }`. The route scopes results to the signed-in cashier's assigned branch and requester.

### Management reads and updates
`GET /api/admin/stock-requests?branch=<branch>` — admin or manager. Managers are forced to their assigned branch; admin may request one branch or all branches. Returns up to 300 newest records.
`PATCH /api/admin/stock-requests/:id` — admin or manager. Supports status (`APPROVED`, `REJECTED`, `ORDERED`, `SUPPLIED`), quantity, and managementNote (max 500 chars). Manager is branch-scoped.
`DELETE /api/admin/stock-requests/:id` — only rejected requests may be permanently deleted; other statuses return 409. Manager is branch-scoped.
`DELETE /api/admin/stock-requests/clear-approved?branch=<branch>` — removes approved requests only; managers remain restricted to their branch.

## Branch transfers

`POST /api/branch-transfers` — admin, manager, or cashier.
Body includes `fromBranch`, `toBranch`, and `lines` (1–100 entries of `{ itemId, quantity }`).
- Source and destination must be different active branches.
- Managers and cashiers can only send from their assigned branch.
- Duplicate item IDs are rejected.
- Stock goods must have sufficient source-branch stock. Internal-use / non-stock goods can be transferred without stock adjustment; services are rejected.
- Creation atomically updates source stock with a revision check and creates an `IN_TRANSIT` transfer. A revision conflict returns 409; client must refresh and let the user reconcile.
- Success is 201 with `{ ok, transfer }`.

The collection GET route returns transfers visible to the signed-in user: admin sees all non-archived transfers; other roles see transfers involving their branch. The source also contains transfer archive/action routes; exact receive/reject request bodies still need separate review before implementation.

## Quotations and invoices

`GET /api/documents?branch=<branch>&type=ALL|QUOTE|INVOICE` and `POST /api/documents`.
Allowed roles: admin, manager, cashier. Cashiers are forced to their assigned branch; managers are branch-scoped; branch must be active.
- GET returns up to 300 newest documents for the selected branch and type.
- GET with `nextNumber=1` and type QUOTE or INVOICE returns a preview number. This is not a committed document number.
- POST accepts `type` (QUOTE or INVOICE), non-empty `lines` (max 100), customer, issueDate, dueDate, currency (USD or ZiG), and discount. Each line has name, qty, unit, unitPrice, and optional description.
- Server validates totals and allocates the authoritative document number. Offline drafts must retain a local temporary ID and must not invent an official number.

Document update/delete/convert and branch banking/settings actions require further route review.

## Accounting journals

`POST /api/admin/accounting/journals` — administrator only.
Body: `{ entryDate, description, branch, currency, exchangeRate, sourceType, lines }`.
- Date must be YYYY-MM-DD; description 3–300 chars.
- Currency USD or ZiG; positive finite exchange rate.
- sourceType MANUAL or OPENING_BALANCE.
- 2–50 lines; each line has an active accountId and exactly one positive debit or credit, optional memo up to 200 chars.
- Debits and credits must balance within 0.005.
- Opening-balance entries may use only asset, liability, and equity accounts.
Success 201: `{ ok, id, entryNo, status: "DRAFT" }`.
Posting is a separate action; native UI must preserve the draft/posted distinction and must not post a journal merely because it was saved.

## Supplier payment requests

`POST /api/worker/payment-requests` — assigned cashier only.
Body: `{ payee, reference, note, amount, currency, mode }`.
- Currency USD or ZWG.
- Mode CASH, BANK / SWIPE, or ECOCASH.
- Creates a pending-authorization voucher in the cashier's assigned branch; it is not an authorized payment and must not change balances at request time.

## Native-client implementation rules reinforced by this review

1. Keep cashier branch selection absent; derive branch from the authenticated user.
2. Keep manager data/actions scoped to the manager's assigned branch.
3. Treat server-generated IDs, document numbers, stock, transfer state, and payment authorization as authoritative.
4. Queue only safe offline intents. For requests that change authoritative stock or money, preserve a pending state and reconcile with the server; never display an unconfirmed operation as completed.
5. Preserve HTTP status and server error text, especially 401, 403, 409, and 429.
6. Do not use production endpoints as test probes. Some handlers create tables/indexes on demand; use isolated test infrastructure for runtime testing.
