# Native quotations and invoices — phase 15

## Implemented in the native branch

- Added a Quotations & Invoices screen for cashier and manager workspaces.
- The register loads from the authenticated, branch-scoped `GET /api/documents?branch=...` endpoint.
- The first native draft form supports quotation or invoice, customer, issue and due dates, currency, one described line, quantity, unit, unit price and discount.
- Totals are calculated locally and bounded by basic validation before a draft is saved.
- Local drafts are stored in encrypted Android preferences and keyed by user ID plus assigned branch.
- A local draft has a local-only ID and no official number.
- Submission is explicit and online-only through `POST /api/documents?branch=...`.
- The draft is marked as an uncertain submission before sending. It is not automatically replayed after a network error or ambiguous response because the production endpoint allocates the official number and does not expose a client idempotency key.
- Only a server response containing both a document ID and official number is treated as a confirmed issued document.
- Manager navigation now includes Quotations & Invoices. Cashiers retain their assigned branch and do not select one.

## Not yet implemented

- Multiple document lines in the native form (the current initial form submits one line).
- Edit, delete, quote-to-invoice conversion, document PDF export, print/share/email/WhatsApp actions, and branch document/bank settings.
- Full original production document styling and PDF parity.
- Admin navigation entry for this module.
- A safe recovery UI that searches the register for a draft whose submission outcome is unknown.

## Safety and verification

- No production records, numbering counters, Worker code, or database were changed.
- No APK build, compilation, emulator test, or device test has been run.
- This is a first functional slice, not a claim of complete document-module parity.
