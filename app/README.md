# Wimbrooke Next App

This directory is the new frontend application. It is intentionally separate from the legacy bundled Worker.

## Current foundation

- Sign-in uses the deployed API contract: `POST /api/auth/login` with `identifier` and `password`; a successful response must contain `token` and `user`.
- A saved token is checked with `GET /api/auth/me`. Only HTTP 401/403 clears the saved session; network errors retain it for retry.
- Explicit sign-out clears the local session and attempts `POST /api/auth/logout`.
- IndexedDB has separate stores for branch-scoped snapshots, an outbox, and sync metadata.
- Outbox commands have stable idempotency keys and are acknowledged only after an adapter returns an explicit confirmed result.
- Unknown command types, conflicts, and failed requests are retained rather than silently discarded.

## Not yet connected

- The Pages preview does not yet have a new-app API Worker. Do not point it at the production Worker.
- No production credentials, customer data, staff data, or financial records are included.
- Browser-only offline credential verification is not implemented. The old app uses a native `WimbrookeOffline` bridge; the new app needs its own reviewed secure device/session mechanism before offline sign-in is enabled.
- Foreground cashier sale replay exists in `app/src/core/cashier.js`, and stock/transfer/supplier-payment draft replay exists in `app/src/core/operations.js` and `orders-payments.js`. These use direct API calls; they are not registered with the generic `app/src/core/sync.js` adapter registry. The generic outbox is infrastructure, not a claim that every offline workflow is complete.
- App-closed background sync is not implemented: there is no service-worker registration/handler or restricted background credential. Do not add one until an isolated development API Worker is connected and tested; the Pages preview must not call the production Worker.
- Offline payload encryption and key lifecycle must be designed before storing sensitive business records in this browser database.

## Development rules

- Use synthetic data only.
- Keep the new API and D1 environment isolated from production.
- Do not implement role security only in the browser.
- Do not remove an outbox item until the server confirms the matching idempotent command.
- Do not represent an unverified offline electronic payment as verified.
- Keep the existing live Wimbrooke app untouched until the user explicitly approves a separate production cutover.
