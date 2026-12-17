# Offline quotations and invoices — phase 21

## Added
- The branch document register is cached in encrypted app preferences after a successful server refresh. When offline, the screen loads the last saved register instead of showing a fetch failure.
- New quotation and invoice drafts continue to save locally in encrypted preferences. Online submission is disabled while offline; drafts remain marked local and are not treated as issued documents.
- Offline quotation conversion is queued as a pending action. No invoice number is invented; the server allocates the official number when sync succeeds.
- Offline document removal is queued as a pending action. The document remains on the server until the delete endpoint confirms it.
- Pending conversion/removal actions are stored in encrypted preferences, scoped to user and branch.
- While the document screen remains open, it checks for validated internet periodically and attempts to synchronize queued actions. It refreshes the server register and retains unresolved actions for another attempt.
- A queued action is visibly labelled PENDING SYNC. Server confirmation is required before the UI describes it as completed.

## Not yet complete
- Offline editing of already-issued documents and its conflict handling.
- Background synchronization after the app is closed. Current retry polling runs only while the document screen is open.
- Document-specific PDF generation, printing, sharing and delivery workflows.
- First-time offline use cannot show server documents that have never previously been cached on that device.

## Safety
- A failed or uncertain conversion is checked against the refreshed register before the queued action is cleared.
- Delete requests are only cleared after a successful response or register confirmation that the document is absent.
- No production API was called during implementation; no live records or counters were changed.
- No APK build, Kotlin compilation, emulator or device test has been run.
