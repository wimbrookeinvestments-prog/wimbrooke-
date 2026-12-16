# Production screen and role-navigation inventory — phase 5

Source: read-only inspection of the live Worker source backup on `native-apk-live-production`. This records the production navigation contract for the native rebuild. It does not represent implemented Android screens.

## Shared shell
- Header includes connectivity status, notifications bell/count, and explicit sign-out.
- Admin and accountant use the dark slide-out admin navigation; cashier has a separate cashier navigation.
- Branch/admin tools include branch selector, Manage, Auto-Print, printer calibration and other branch tools.
- Preserve the source system's navigation semantics and role filtering; do not flatten all roles into one dashboard.

## Administrator navigation
1. POS & Catalogue (`pos`)
2. Ledgers & Accounts (`ledgers`)
3. Currency & Exchange Rate (`currency`)
4. Quotations & Invoices (`documents`)
5. Accounting & Finance (`accounting`)
6. Orders & Vouchers (`orders`; related internal tabs include purchase-orders, payment-authorizations, payment-vouchers)
7. Payroll (`payroll`)
8. Staff & Activity (`staff`)
9. Stock Requests (`stock-requests`)
10. Branch Transfers (`branch-transfers`)
11. Reports & Analytics (`reports`)
12. Customer Database (`customers`)
13. Supplier Database (`suppliers`)
14. Bluetooth Devices (`bluetooth`)

Branch & Admin Tools are a separate section, not an ordinary dashboard card. The admin branch selector is part of that section. Production render logic blocks the main workspace until an administrator has selected a branch. The native flow must retain the required branch selection and then show POS & Catalogue as the initial workspace.

## Accountant
- Separate Accountant Dashboard (`accountant-home`), not embedded in Administrator Dashboard.
- Accountant navigation is restricted to Branch Transfers and Reports & Analytics, in addition to the accountant home.
- The production renderer forces the accountant back to `accountant-home` if another tab is selected.
- Branch context comes from the accountant's assigned branch. Transfer processing scope is independently enforced by the API contract (destination branch only).

## Manager
- Separate Manager Dashboard (`manager-home`) showing assigned branch context.
- Dashboard actions: POS & Sales, Branch Transfers, Stock Requests, Reports.
- Branch data must remain scoped to the manager's assigned branch.

## Cashier / worker
- Separate cashier workspace and menu; no branch selector.
- Cashier render destinations include POS workspace, Quotations & Invoices, My Sales/History, Stock Requests, Low Stock, Bluetooth Devices, and Branch Transfers.
- Cashier branch is always taken from the authenticated staff assignment.
- Do not expose administrator tools or manager/accountant dashboard routes to a cashier.

## Main renderer routing confirmed
- Admin with no selected branch: display branch-selection prompt and stop rendering other workspace content.
- Accountant: only accountant-home, branch-transfers and reports are allowed.
- Manager: manager-home is a distinct dashboard.
- Cashier: dedicated renderer handles its workspace and permitted sub-screens.
- Admin/manager shared screens include branch transfers, Bluetooth, documents, POS, ledgers, currency, accounting, orders/vouchers, payroll, staff, stock requests, customers, suppliers and reports.

## POS summary behaviour confirmed
- POS summary filters current branch sales by DAY, WEEK, MONTH or YEAR.
- Voided sales are excluded from totals.
- Credit totals are distinguished from cash/digital totals.
- Catalogue filters out inactive, non-saleable and internal-use items.
- Search supports item name and unit of measure.
- Cart total is calculated from quantity × unit price. Preserve the actual checkout and payment validation contract; do not infer tax or discounts from this summary.

## Native implementation checklist
- Implement navigation as role-gated destinations with back-stack behaviour, not merely a collection of unconnected screens.
- Preserve separate admin, manager, accountant and cashier workspaces.
- Keep branch selection out of cashier screens.
- Keep accountant features outside the Administrator dashboard.
- Treat menu labels and tab keys above as production references. Additional modals, forms, and sub-workflows still require detailed source inspection before their Android implementation is considered complete.
- No production endpoint was called; no production data was changed; no APK build or device test is claimed.
