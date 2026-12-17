# Administrator exchange-rate screen — phase 23

Implemented on `native-apk-live-production-fresh`.

## Connected workflow
- Added an Administrator-only Currency & Exchange Rate screen.
- Displays the current ZiG-per-USD value from the active branch POS snapshot.
- Validates a new rate locally as a finite number in the verified production range 0.01–100,000,000.
- Requires a validated network connection before saving; offline mode never queues or applies this financial setting.
- Sends the verified `POST /api/admin/pos/exchange-rate` request with JSON `{ "rate": number }` and the authenticated bearer token.
- On success, refreshes the POS state from the production API and updates the encrypted local POS snapshot.
- On HTTP 409, tells the administrator that another update occurred and that the current server rate must be refreshed and reviewed before retrying. It does not blindly retry.
- Includes a Back action to the Administrator Dashboard.

## Safety and verification
- This is a code change only. No production endpoint was called during development, no exchange rate was changed, and no live records were modified.
- Source was read back from GitLab after commit.
- No Gradle compile, APK build, or device test has been performed. UI behavior and server response compatibility remain to be validated during the planned final test/build phase.
