# Administrator ledgers and accounts overview — phase 24

Implemented on `native-apk-live-production-fresh`.

## Native screen
- Connected the Administrator Dashboard's **Ledgers & Accounts** module to the verified `GET /api/admin/accounting/bootstrap?branch=...` endpoint.
- Loads the production chart of accounts, recent journal entries, posted-journal trial-balance rows, branch list and summary counts.
- Provides an ALL-branches scope and individual branch scopes, matching the server contract.
- Shows account code/name/type/normal balance/active status, journal entry number/date/description/branch/currency/status and debit/credit totals.
- Provides refresh and Back-to-Administrator-Dashboard navigation.
- The request is made only when the administrator opens this screen or explicitly refreshes/changes branch scope. It is not used as a startup health check.

## Safety
- Screen is read-only. It does not create accounts, create/post/delete journals or change balances.
- Requires validated network connectivity; no offline figures are presented as current server data.
- Non-admin roles cannot route into this screen.
- No production endpoint was called during development; no live records changed.

## Verification
- Updated Kotlin source was read back from GitLab and checked for the admin route, screen, bootstrap endpoint and the three data sections.
- No Gradle compile, APK build, visual comparison or device test has been performed.
