# Verified production API contracts — phase 8: payroll persistence

Read-only review of the production Worker backup on reference branch `native-apk-live-production`. No production endpoint was called and no live record was changed.

## How payroll is loaded

Payroll employees are not loaded from a dedicated payroll API. The production POS-state GET handler returns the selected branch's employee list as `state.employees`, projected from `shared.branchEmployees[branch]`. For worker/cashier accounts, the handler deliberately returns an empty employee list. The native app must not expose payroll to workers.

## How payroll is saved

The production UI saves payroll through `PUT /api/pos/state`, not a payroll-specific endpoint.

- Requires an authenticated session and permits only admin or manager roles; worker accounts receive 403.
- Requires a valid state object, a current existing branch selected in `state.activeBranch`, and the exact `expectedUpdatedAt` value. Stale state returns 409; clients must reload and reconcile rather than overwrite.
- Server writes `state.employees` into `branchEmployees[activeBranch]`; it preserves other branch employee lists and shared financial/stock structures.
- Server checks the shared payload size (800 KB), writes using an optimistic updated_at guard, and audits the save.
- Payroll audit events are emitted when an employee is new or any of these fields changes: basicSalary, bonus, cashIn, PAYE, NSSA, medicalAid, funeralPolicy, overtime hours, or period.
- The inspected PUT handler validates branch existence but does not visibly enforce that a manager's assigned branch equals the selected branch. Therefore, native payroll writes should be restricted to administrators until the production authorization rule is verified or corrected. Do not assume a manager is safely branch-scoped for payroll.

## Production payroll calculations and employee workflow

The existing UI calculates payroll locally from stored employee fields; the reviewed code does not show a server-side payroll calculation or payroll approval/payment action.

- Overtime amount = 1.5x hours × 6.50 plus 2.0x hours × 9.00.
- Gross = basic salary + overtime.
- Total earnings = gross + bonus + cash-in/allowance.
- Deductions = PAYE + NSSA + medical aid + funeral policy.
- Net pay = total earnings − deductions.
- Employee records include employee number, full name, position, national ID, branch/address, contact details, pay period, salary, overtime, leave accrued/taken and manual deductions.
- Existing UI supports adding employees, editing payroll, clearing payroll amounts while retaining employee/leave data, permanently deleting an employee and the employee's stored payslip history, downloading an A4 payslip PDF, and sharing payslip text by WhatsApp/email.
- The employee add flow currently generates IDs with a random two-digit suffix. A native implementation must avoid collisions and preserve existing employee IDs rather than regenerate them.
- The payslip PDF is a styled A4 confidential document with a navy header, company identity, pay period, document date, employee details, earnings and deductions. Preserve the existing design; do not substitute the cashier receipt PDF.

## Native safety requirements

- Implement payroll loading only for the authorized administrator workspace.
- Restrict native payroll editing to admin until manager branch authorization is explicitly fixed/verified server-side.
- Use the shared POS-state revision for concurrency; never blind-overwrite payroll data.
- Do not present locally calculated net pay as payment confirmation. The reviewed workflow calculates and stores payslip figures; it does not execute payroll disbursement.
- Preserve employee identifiers, leave balances, prior payroll periods and stored history when editing a single period.
- Do not clear or delete payroll history except through an explicit user action with the same confirmation semantics as production.
- No APK build, compilation, device test, production API call or live data change was performed.
