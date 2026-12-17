# Native quotations and invoices — phase 18 recovery improvement

## Implemented
- Added a safe server-register reconciliation action for local drafts whose submission outcome is unknown.
- The action refreshes the branch-scoped document register and compares type, customer, issue date, currency and total.
- Possible matches are shown with official number, type, status and amount for manual comparison.
- A possible match does not automatically mark a draft issued or delete it; the cashier/manager must verify the official record.
- Unknown-outcome drafts remain blocked from resubmission. The app does not create a duplicate official document simply because a network response was lost.
- A fresh local draft still follows the explicit online submission path and is removed only after the server confirms both document ID and official number.

## Safety and limitations
- Matching is a candidate check, not proof of identity; two legitimate documents can share the same visible fields.
- No automatic retry or automatic draft deletion is performed for an unknown outcome.
- Full edit/delete/conversion, multiple lines, PDF/print/share/email/WhatsApp, branch settings, and original production styling remain outstanding.
- No production records, numbering counters, Worker code, or database were changed.
- No APK build, compilation, emulator test, or device test has been run.
