# Wimbrooke Next — Rebuild Plan

## Safety boundary
- This branch is isolated: `rebuild/wimbrooke-next`.
- Do not deploy this branch to the production Pages project or production Worker.
- Do not modify the production Worker `wimbrooke-enterprise-api`, its D1 database `wimbrooke_enterprise`, production routes, or production records during development.
- Treat the currently deployed Worker source as the authoritative behaviour reference. The GitLab source used to seed this branch is not byte-for-byte identical to the deployed Worker; reconcile against the deployed source before replacing any behaviour.
- Use synthetic development data only. Do not copy customer, staff, sales, payment, or accounting records into development.

## Product scope to preserve
- Existing Administrator, Manager, Accountant, and Cashier roles and their authorised workflows.
- POS catalogue, cashier sales, customers, suppliers, stock, stock requests, branch transfers, orders/vouchers, payment verification, receipts/printing, ledgers, accounting, payroll, reports, documents, notifications, and virtual payment balances.
- Existing online operation must remain available alongside offline operation.
- Cashier branch assignment comes from the cashier account; cashiers do not select a branch.
- Admin branch selection remains available at sign-in; after selection, Admin lands on POS Catalogue.
- Accountant dashboard remains separate from the Administrator dashboard.

## Rebuild work stages
1. **Baseline capture:** inventory deployed routes, D1 schema, role permissions, UI modules, and current workflows; record differences between deployed source and repository branches.
2. **Structure:** separate UI, API handlers, shared domain logic, persistence, and offline/sync modules without changing business rules.
3. **Core workflows:** implement authentication/session behaviour, role-aware navigation, catalogue/stock, sales, payments, receipts, and printing.
4. **Offline-first operation:** local durable queue and data store; idempotent sync; conflict handling; online/offline status; receipts available offline. Extend this to Eco and the other relevant sections.
5. **Business modules:** transfers, stock requests, orders, customer/supplier records, ledgers, accounting, payroll, reports, documents, notifications, and virtual balances.
6. **Verification:** automated tests plus role-by-role and online/offline acceptance tests using synthetic data.
7. **Release gate:** deploy only to an isolated preview and obtain explicit approval before any production cutover.

## Acceptance principles
- Additive changes; preserve existing menus, features, records, and workflows.
- Offline sales and receipts must behave like normal sales, not merely save a pending record.
- Payment verification must not fail solely because the device is offline; queue eligible work safely for later verification/sync.
- Auto-sync resumes when connectivity returns, without duplicate sales or payments.
- Receipt printing must not depend on a failing canvas `toDataURL` path.
- No automatic sign-in; an authenticated session remains active until explicit sign-out, subject to secure expiry policy.
- Notifications must be role/audience scoped, timely, and deduplicated.
