# Native quotations and invoices — phase 19 multi-line documents

## Implemented
- The native quotation/invoice draft now supports multiple item or service lines, up to the production limit of 100.
- Each line carries description, quantity, unit and unit price.
- Draft totals sum all line totals, then apply the document discount.
- The submit request now sends the complete `lines` array using the production field names: `name`, `qty`, `unit`, `unitPrice`, and `total`.
- Draft previews show all saved line descriptions and quantities.
- Existing one-line encrypted drafts are read through a backward-compatible fallback and remain available after this data-model change.
- Uncertain submission reconciliation now compares the multi-line draft total against the branch register; candidate matches remain manual-review only.

## Still outstanding
- Edit/delete issued documents, quote-to-invoice conversion, full document details, PDF export, print/share/email/WhatsApp, branch document settings, and original production visual parity.
- The current native screen has not been compiled or visually tested; numeric field editing and all edge cases still need a build/device pass.

## Safety
- No live API calls, production records, numbering counters, Worker code, or database changes.
- No APK build or device test has been run.
