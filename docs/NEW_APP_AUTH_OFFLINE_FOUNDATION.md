# New App Authentication and Offline Foundation

## Verified legacy API contract

The deployed Worker client calls:

- `POST /api/auth/login` with JSON `{ identifier, password }`; successful response must include both `token` and `user`.
- `GET /api/auth/me` with `Authorization: Bearer <token>`; successful response must include `user`.
- `POST /api/auth/logout` with the bearer token.

The deployed session lookup checks a hashed token against an unexpired session row and an active staff account. HTTP 401/403 means the saved session is no longer authorized. A network failure alone does not prove the session is invalid.

## New frontend status

Implemented on the isolated branch:

- Central API client with distinct network, 401, 403 and 409 error codes.
- Login form and explicit sign-out.
- Saved-session verification on app startup.
- Browser IndexedDB stores for snapshots, outbox commands and metadata.
- Stable idempotency keys and acknowledgement only after explicit server confirmation.
- Failed/conflicting/unknown commands remain in the outbox.

## Offline safeguards and remaining work

- The legacy app's offline sign-in depends on a native `window.WimbrookeOffline` bridge that verifies a credential saved after an online sign-in. Do not emulate this using a plain browser password cache.
- Browser-only offline sign-in is not enabled in the new app until a secure device credential/session mechanism is designed and tested.
- IndexedDB currently provides durable storage, not encryption at rest. Do not persist sensitive customer, staff, payment or financial payloads until encryption/key management is implemented.
- No cashier sale or payment adapter is registered yet. No offline sale is claimed as complete.
- Before a cashier adapter is added, confirm the live sale payload, idempotency response, branch scope and provisional receipt contract against the deployed Worker.
- A queued electronic payment must remain pending verification until the server explicitly confirms it.
- Test browser and installed-app contexts separately, including restart, expired session, partial sync, duplicate retry and reconnection during a sale.

## Safety boundary

All changes remain on `rebuild/wimbrooke-next`. Do not deploy this branch to the production Pages project, replace the active Worker, or write to the production D1 database.
