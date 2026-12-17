# Cashier sale durable idempotency recovery

## Implemented
- The exact cashier sale JSON payload, including its client request ID and payment legs, is saved to encrypted Android preferences before the network submission.
- The pending record is scoped to the authenticated cashier ID and assigned branch.
- A network error leaves the exact payload and idempotency key saved. The app does not mark the sale paid, allocate a local receipt number, or change local stock/balances.
- On reopening the POS screen, a clearly labelled pending-sale panel allows the cashier to check/resume the same request when online.
- Recovery resends the exact stored JSON body with the original `Idempotency-Key` and `clientRequestId`; it does not create a fresh sale request.
- A new checkout is disabled while a pending sale exists, preventing a second sale from being created before the first request is resolved.
- The pending record is cleared only after the server returns a confirmed sale receipt.

## Important boundary
This depends on the production API's previously verified idempotency contract for `POST /api/cashier/sales`. A pending request remains unconfirmed until the server returns the sale. A failed or interrupted request must be resumed using the same saved key and exact body.

## Verification status
- Source changes were committed to the native development branch.
- No production API request was made.
- No APK build, Kotlin compilation, emulator test, or device test was performed. Those checks remain required before release.
