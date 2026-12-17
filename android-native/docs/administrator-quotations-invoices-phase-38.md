# Administrator quotations and invoices — phase 38

- Connected Administrator Dashboard > Quotations & Invoices to the existing native business-document workflow.
- The admin screen is scoped to the currently selected administrator branch by passing a branch-scoped staff view into the existing screen.
- Reuses the established quotation/invoice register, draft handling, online submission, quote-to-invoice conversion, PDF export, and pending-action reconciliation logic rather than creating a parallel implementation.
- The inspected production GET/POST /api/documents route allows admin, manager and worker; manager and worker branch restrictions are enforced server-side. Administrator may select an active branch.
- Back returns to Administrator Dashboard. Existing worker/manager route remains unchanged.
- No production endpoint called and no live documents created or changed. No compile, APK build or device test performed.
