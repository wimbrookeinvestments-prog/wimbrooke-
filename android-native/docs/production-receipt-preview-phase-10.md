# Native parity phase 10 — server-confirmed receipt preview progress

## Implemented in the native source branch

- Expanded the receipt model to retain customer phone, customer address, subtotal and exchange rate in addition to receipt ID/date/customer/branch/currency/total/status/cashier/lines/payment legs.
- Checkout passes the administrator-provided exchange rate through to the receipt model; the receipt parser prefers the exchange rate returned by the server.
- The immediate post-checkout receipt preview now shows the official server receipt ID, date, branch, cashier, customer contact details, item rows, subtotal, payment legs, total and sale status.
- Cashier history receipt preview now also shows customer contact details, cashier and subtotal.
- The UI explicitly states that printing and PDF export are not connected yet.

## Remaining receipt parity

- Company logo, exact company details and TIN from the production state/settings.
- Per-branch receipt settings and 58mm/80mm/110mm/A4 layouts.
- Exact production typography, spacing, receipt header/footer and paper rendering.
- Built-in printer and Bluetooth/system print implementation.
- PDF export and separate cashier transaction PDF history.
- Receipt reprint UI and server authorization/error states.
- Confirm API field names and formatting with a safe test environment, not the live production Worker.

## Verification status

- Source read back from the fresh GitLab branch and key additions checked.
- No Gradle build or APK build was run; Kotlin compilation and runtime behavior remain unverified.
- No production API calls, Worker edits, production data changes or live deployments were made.
