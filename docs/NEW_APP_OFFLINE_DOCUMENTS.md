# Offline quotations and invoices

## Live API behavior inspected

- `GET /api/documents?branch=...` returns up to 300 documents for the requested branch. Worker/cashier access is limited to the assigned branch; managers are similarly branch-limited.
- `POST /api/documents?branch=...` creates a quotation or invoice, validates customer, dates, 1–100 lines, quantities and prices, computes totals, and allocates the document number server-side.
- Document numbering uses a shared server counter and the current API does not accept a client idempotency key. An offline device must never invent or reserve an authoritative document number.
- `PATCH /api/documents/{id}` uses an updated-at conditional update and rejects stale edits with 409. Worker edits are limited to documents they created in their branch.
- `DELETE /api/documents/{id}` enforces branch/creator permissions and audits the deletion.
- Branch document settings and bank details are managed through the separate administrator settings endpoint.

## New app offline foundation

- Document register snapshots are cached by signed-in user and branch.
- Only document identity, dates, customer contact fields, line descriptions, quantities, prices and totals are cached. Branch bank account details are deliberately excluded from this local cache.
- Quotations and invoices can be drafted offline. The local draft has no official number and is not represented as an issued document.
- Draft totals are recalculated and validated locally, with line count and amount bounds.
- Submission is explicit and online-only. A local status is persisted before POST.
- A confirmed response must contain a server document ID and official number before the local draft is removed.
- A lost response, conflict, or server-side ambiguous failure locks the draft as `SUBMISSION OUTCOME UNKNOWN`. It must be checked against the server register before any further attempt.
- No automatic replay is enabled because the live creation endpoint has no durable idempotency support and allocates numbers server-side.

## Not yet implemented

The new app does not yet include the full document creation/register UI, offline PDF rendering, print/share workflows, editing, deletion, quote-to-invoice conversion, or branch document settings. Those require parity work against the live forms and actions. Existing live document records and numbering are unchanged.
