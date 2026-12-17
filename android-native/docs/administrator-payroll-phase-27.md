# Administrator payroll review — phase 27

Implemented on `native-apk-live-production-fresh`.

## Native screen
- Connected Administrator Dashboard → Payroll.
- Loads the selected branch using authenticated `GET /api/pos/state?branch=...`.
- Reads `state.employees` for that branch, matching the production state contract.
- Shows employee number, name, position, pay period, basic salary, overtime, bonus, allowance, deductions and calculated net pay.
- Branch selector and manual refresh are provided.
- Administrator-only route; Back returns to Administrator Dashboard.

## Calculation parity
- Uses production field names: `ot15Hours`, `ot20Hours`, `paye`, `nssa`, `medicalAid`, `funeralPolicy`, `empNo`.
- Overtime = 6.50 × 1.5x hours + 9.00 × 2x hours, as in the production payroll calculation.
- Net pay = basic salary + overtime + bonus + cash-in/allowance − deductions.

## Safety boundary
- Read-only; no payroll save, clear, delete or employee creation is exposed.
- Payroll writes remain restricted to administrator pending verification of manager branch authorization.
- Figures are labelled calculated only, not payment confirmation.
- Offline mode does not present payroll figures as current.

## Verification
- Source read back from GitLab; route, endpoint, field names and calculation were checked against the read-only production Worker backup.
- No production endpoint was called during development; no live payroll data changed.
- No Gradle compile, APK build or device test has been performed.
