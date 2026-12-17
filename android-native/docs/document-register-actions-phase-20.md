# Native document register actions — phase 20

## Production contracts reviewed from the read-only source backup
- Edit: `PATCH /api/documents/{id}`. Server enforces role, branch, cashier ownership, converted-quote immutability, valid document number, 1–100 lines, dates, totals, and optimistic concurrency.
- Remove: `DELETE /api/documents/{id}`. Server enforces branch and cashier ownership and writes an audit record.
- Convert: `POST /api/documents/{id}/convert`. Server allocates the official invoice number and atomically creates the invoice while marking the quotation converted; repeat conversion is rejected.
- The native app does not call any of these endpoints until a user explicitly chooses the corresponding action.

## Implemented in native branch
- Document register cards now expose Remove with a confirmation dialog. The app only removes the local card after the server confirms deletion.
- Unconverted quotations expose Convert to Invoice. The app uses the production conversion endpoint, waits for the official invoice ID and number, then refreshes the branch register.
- Converted quotations do not show the conversion action.
- API errors, including authorization and conflict responses, are shown to the user; server permissions remain authoritative.

## Still outstanding
- Editing an issued document via PATCH, including document number, customer contact/address, reference, terms, notes, signature, and all lines.
- Document PDF/print/share/email/WhatsApp, admin-only branch details and banking settings, and exact original production screen/PDF visual parity.
- Admin document screen routing and explicit selected-branch parameter handling need completion before claiming full admin parity.

## Safety and verification
- Read-only inspection of the legacy source backup only; no production endpoint was called.
- No live database, records, document counters, Worker code, or production deployment changed.
- No APK build, Kotlin compilation, emulator or device test has been run.
