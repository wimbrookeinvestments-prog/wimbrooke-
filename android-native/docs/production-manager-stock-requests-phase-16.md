# Native manager stock requests — phase 16

## Implemented
- Added a dedicated Stock Requests screen for the manager role.
- Manager requests are loaded only for the manager's assigned branch using the production stock-request register endpoint.
- Displays item, requested quantity/unit, priority, requester, date, reason, status, and management note.
- Supports updating the requested/approved quantity and management note.
- Supports the production statuses APPROVED, REJECTED, ORDERED, and SUPPLIED.
- Uses the production PATCH route for updates.
- Saves the last loaded list in encrypted Android preferences scoped to manager user ID and assigned branch.
- Offline mode is read-only; all update controls are disabled.
- Explicitly states that approval changes request status only; it does not receive stock or make a payment.
- Cashier Stock Requests route remains separate and unchanged.

## Safety
- The manager's branch is taken from the signed-in account. No branch selector was added.
- No live records or production services were changed.
- No stock movement, purchase order, voucher, or payment is performed by this screen.

## Verification limits
- Source route, endpoint names, request fields, statuses, and production UI behavior were inspected in the legacy source.
- No production API request was made.
- No compilation, APK build, emulator test, or device test has been run.
- Server-side role authorization remains authoritative and must be confirmed in the final integration test.
