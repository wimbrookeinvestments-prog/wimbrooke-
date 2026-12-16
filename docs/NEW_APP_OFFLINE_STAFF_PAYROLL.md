# Offline staff and payroll safety

## Live permission and data model

- Staff administration is exposed through `GET/POST /api/admin/staff` and `PUT/DELETE /api/admin/staff/{id}`. The UI and API require administrator authority for staff creation, account status changes, password resets, and deletion.
- Staff activity is served by `GET /api/admin/activity`, also administrator-only. The staff list response contains email and account metadata; the new offline projection deliberately strips those fields.
- The shared `GET /api/pos/state` projection returns branch-specific employee/payroll rows for every non-worker authenticated role, including accountant. The cashier/worker projection explicitly returns `employees: []`.
- The shared state `PUT /api/pos/state` permits only administrator and manager roles. It writes branch employee records under `branchEmployees[branch]`, using a whole-state optimistic revision check. Cashiers and accountants cannot write payroll through this route. Accountant payroll write permissions need a dedicated, explicitly authorized API before the new app enables them.
- Existing payroll records are part of branch employee state, not a dedicated payroll API. Payroll calculations include basic salary, overtime, bonus, cash-in/allowance and deductions (PAYE, NSSA, medical aid and funeral policy).

## New app foundation

- Staff directory reads are administrator-only and cached by administrator identity.
- The local directory projection includes only ID, username, display name, role, branch and active status. It excludes email, password material, salary, deductions and payslip details.
- Offline staff directory access is read-only. Account creation, password changes, activation/deactivation and permanent deletion require a live server response.
- Staff activity is not cached offline because audit details may include sensitive information.
- A pure payroll calculator is provided for use by a payroll screen. It validates non-negative numeric inputs and calculates gross earnings, deductions and net pay without storing employee payroll data.

## Security blocker before full offline payroll

The new app's IndexedDB store currently does not provide encryption at rest or a verified device-key lifecycle. Salary, deductions, employee contact data and payslips are sensitive. Therefore this phase deliberately does not persist payroll data, offline payroll edits, or payslips. Do not put payroll values into the general workspace cache or browser localStorage.

Full offline payroll editing and payslip access require an encrypted device vault with account/device binding, key rotation/revocation, logout handling, and safe conflict/idempotency rules. Until that exists, payroll is calculation-ready but not an offline saved payroll workflow.

## No production changes

This work is limited to the isolated rebuild branch. It does not alter production staff, payroll, or D1 records.
