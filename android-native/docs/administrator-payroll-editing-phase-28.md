# Administrator payroll editing — phase 28

Implemented on `native-apk-live-production-fresh`.

- Administrator-only Payroll route now has an employee editor.
- Editable employee details: employee number, position, phone and email.
- Editable pay fields: basic salary, overtime 1.5x/2x hours, bonus, cash-in/allowance, PAYE, NSSA, medical aid and funeral policy.
- Editable leave accrual and leave taken; leave taken cannot exceed accrued leave.
- Pay period is stored as `payPeriod` and the display period is updated.
- Monthly overview shows employee count and calculated net payroll; employee rows show remaining leave.
- Save is online-only. It fetches the latest branch state, modifies only the selected employee in that branch, and sends the complete projected branch state using the production `PUT /api/pos/state` contract with `expectedUpdatedAt`.
- The server's revision check rejects stale writes (409) rather than overwriting newer changes. Server audit logging records payroll field changes.
- No offline payroll writes, automatic payment, bank/wallet deduction, payslip payment status, employee creation or deletion has been added.
- Calculated net payroll is clearly not represented as proof of payment.

Verification: GitLab source readback checks route, editor, fields, online guard and revision token. No production endpoint was called. No live payroll data changed. No compile, APK build or device test has been performed.
