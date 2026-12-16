# New App Role Permission Audit

Audit date: 2026-12-16  
Scope: isolated rebuild branch only. No production resources changed.

## Client-side role boundaries currently implemented

| Capability | Administrator | Manager | Accountant | Cashier |
|---|---|---|---|---|
| Staff directory, create/reset/delete accounts | Yes | No | No | No |
| Accounting bootstrap and official journal submission | Yes | No | No | No |
| Payroll calculator | Yes | Yes | Yes | No |
| Stock request approval panel | Yes | Yes | No | No |
| Create branch transfer draft | Yes | Assigned source branch only | No | Assigned source branch only |
| Receive/reject branch transfer | Yes | Not exposed in current UI | Only assigned receiving branch | Not exposed in current UI |
| Purchase order draft | Yes | Yes | No | No |
| Supplier payment draft | Yes | Yes | No | Cashier-specific endpoint only |

These are UI/module restrictions, not a substitute for server authorization. Every write must be independently validated by the API against the authenticated session, role, and branch.

## Important implementation findings

1. The new app's manager and accountant UI must not be treated as security enforcement. Backend routes must check role and branch on every request, including transfer receive/reject and stock approval.
2. The new app's cashier supplier-payment endpoint accepts only the worker role. Manager-created supplier-payment drafts must remain local and clearly marked as drafts until a matching manager-authorized endpoint is confirmed. Do not submit them through the cashier endpoint.
3. Branch transfer creation and supplier-payment voucher creation do not currently have a confirmed durable idempotency contract. The new app therefore persists a submission marker before sending and locks an ambiguous/network-failed submission as SUBMISSION OUTCOME UNKNOWN. Do not automatically replay these writes.
4. The manager stock-approval workflow and accountant receiving-branch transfer actions are present in the new UI, but must be verified against backend route guards and payload contracts before release.
5. Accountant access is distinct from administrator accounting access. The current accountant payroll screen is a calculation-only view; it does not save payroll or post journals.
6. The live database's staff role CHECK constraint currently excludes accountant even though the deployed Worker accepts that role. See NEW_APP_STAFF_ROLE_SCHEMA.md. No production migration was attempted.

## Release gates

- Verify all route guards from the authoritative deployed Worker source and encode the same constraints in the new backend.
- Add automated tests for cross-branch denial, wrong-role denial, and allowed receiving-branch actions.
- Add durable server-side idempotency for branch transfers and supplier-payment requests before enabling automatic replay.
- Keep uncertain writes visible for management reconciliation; never silently discard or retry them.
- Complete role-specific dashboard and navigation tests before any production deployment.
