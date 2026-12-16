# Live API and Permission Map

**Reference:** deployed Cloudflare Worker `wimbrooke-enterprise-api`, version `86e875f5-4602-431f-82b7-92b0295939c1`, inspected 2026-12-16. This document describes observed deployed behavior, not a proposed redesign.

## Safety boundary
- Production Worker and production D1 were inspected only. No production writes, migrations, deployments, or business-row exports were performed.
- Rebuild work belongs on GitLab branch `rebuild/wimbrooke-next`.
- The deployed Worker is the behavior reference. GitLab's `main` is not the live application source; the existing fix branch is not byte-identical to the deployed Worker.

## Identity and role model
- Login/session endpoints: `POST /api/auth/login`, `GET /api/auth/me`, `POST /api/auth/logout`.
- Protected handlers call `sessionUser(req, env)`; missing sessions return HTTP 401. Role/branch checks then return HTTP 403 when access is not allowed.
- Deployed application logic recognizes four roles: `admin`, `manager`, `accountant`, and `worker`. The UI labels `worker` as Cashier.
- Cashier identity is tied to the account's assigned branch (`u.branch`). Cashiers do not choose a branch in the cashier workflow.
- Managers are branch-scoped. Administrator routes can operate across branches, with explicit branch selection where applicable.
- Accountant notification visibility is scoped to Finance/Payroll categories and the assigned branch.
- **Schema compatibility gate:** the inspected `staff.role` table constraint previously appeared to allow only `admin`, `manager`, and `worker`, while deployed Worker account creation explicitly accepts `accountant`. Resolve this apparent mismatch against the actual live schema and migrations before designing or applying any new schema. Do not run a production migration as part of this rebuild.

## Route inventory

| Method | Route | Observed purpose / access |
|---|---|---|
| GET | `/health` | Health check |
| GET | `/api/setup/status` | First-admin setup status |
| POST | `/api/setup/admin` | Initial administrator creation; setup-only |
| POST | `/api/auth/login` | Authenticate and create session |
| GET | `/api/auth/me` | Current session identity |
| POST | `/api/auth/logout` | End current session |
| GET, POST | `/api/admin/staff` | Administrator-only staff list/create |
| PUT, DELETE | `/api/admin/staff/:id` | Administrator-only staff update/permanent delete; protects the signed-in admin and last active admin |
| GET | `/api/admin/activity` | Administrator activity log |
| GET, POST | `/api/cashier/stock-requests` | Assigned cashier's branch stock requests |
| DELETE | `/api/cashier/stock-requests/clear-approved` | Cashier clears own approved requests |
| GET | `/api/admin/stock-requests` | Admin/manager; manager is restricted to assigned branch |
| PATCH, DELETE | `/api/admin/stock-requests/:id` | Admin/manager; manager branch check; deletion is limited to rejected requests |
| DELETE | `/api/admin/stock-requests/clear-approved` | Admin/manager; manager branch-scoped |
| POST | `/api/worker/payment-requests` | Assigned cashier submits supplier payment request |
| POST | `/api/admin/vouchers/:id/authorize` | Administrator authorizes payment voucher |
| POST | `/api/admin/vouchers/:id/reject` | Administrator rejects payment voucher |
| POST | `/api/admin/orders/:id/receive` | Administrator or manager records received quantity |
| GET, POST | `/api/cashier/sales` | Cashier sales history / sale submission |
| POST | `/api/admin/pos/exchange-rate` | Administrator updates POS exchange rate |
| POST | `/api/admin/credit-receipts/:id...` | Administrator credit-receipt action |
| GET, POST | `/api/admin/pending-payment-verifications...` | Administrator payment-verification queue/actions |
| POST | `/api/cashier/receipts/:id...` | Cashier receipt actions |
| GET, POST | `/api/branch-transfers` | Branch-transfer list/request; role and branch rules apply |
| POST | `/api/branch-transfers/:id...` | Branch-transfer decision/action |
| GET | `/api/pos/revision` | POS revision marker |
| GET | `/api/pos/state` | POS state; worker receives assigned-branch filtered state |
| PUT | `/api/pos/state` | Admin/manager shared POS state write; optimistic concurrency via `expectedUpdatedAt` |
| GET | `/api/state` | Application state endpoint |
| GET | `/api/admin/accounting/bootstrap` | Administrator-only accounting bootstrap |
| POST, PATCH, DELETE | `/api/admin/accounting/accounts...` | Administrator-only chart-of-accounts maintenance |
| POST, DELETE | `/api/admin/accounting/journals...` | Administrator-only journal actions |
| DELETE | `/api/admin/accounting/trial-balance` | Administrator-only trial-balance cleanup action |
| GET, POST, DELETE | `/api/admin/accounting/final-reports` | Administrator-only saved final reports |
| GET | `/api/admin/accounting/reports` | Administrator-only accounting reports |
| GET, POST | `/api/documents` | Admin/manager/worker documents; branch/creator restrictions apply |
| PATCH, DELETE | `/api/documents/:id` | Document edits/removal; worker limited to own documents in assigned branch; manager limited to assigned branch |
| POST | `/api/documents/:id/convert` | Convert quotation; worker/manager branch and ownership restrictions |
| GET | `/api/admin/document-settings` | Document settings |
| POST | `/api/notifications/device-token` | Register notification device token |
| GET | `/api/notifications` | Role/category/branch-filtered notifications |
| POST | `/api/notifications/read` | Mark notifications read |

Some parameterized route suffixes are grouped above because the deployed handler uses prefix/suffix matching. The exact action-specific validation must be preserved when implementing each client workflow.

## Permission observations to preserve
- **Administrator:** cross-branch staff and business administration; admin-only accounting endpoints; payment authorization/rejection; broad notification visibility.
- **Manager:** assigned-branch operational management, stock-request approvals, order receipt, branch-scoped documents/transfers and related work. Manager must not gain administrator-only staff/accounting powers merely because the UI shares management components.
- **Accountant:** a distinct UI role and notification audience for Finance/Payroll. The inspected endpoint inventory does not yet establish a complete accountant write/read API surface; do not infer that accountant can use administrator-only accounting endpoints. Inspect all accounting handler conditions and UI calls before implementing accountant screens.
- **Cashier (`worker`):** assigned-branch POS, sales, receipts, own requests and permitted documents. Shared POS state is read through a branch-filtered response; cashier cannot overwrite shared POS records. Cashier must not be asked to select a branch.

## Rebuild implementation gates
1. Extract exact request/response payload contracts for each route before wiring screens.
2. Trace every UI fetch call to its route and record type; preserve payment methods, virtual balances, receipts, and existing operational flows.
3. Resolve the accountant role/schema discrepancy using read-only schema and migration evidence before any new database design.
4. Implement offline queues and idempotent sync in the new app only. Never replay a payment, sale, receipt, voucher, or stock movement twice.
5. Test each role and branch boundary in an isolated environment before considering any production cutover.
