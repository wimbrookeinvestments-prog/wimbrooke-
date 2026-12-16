# Isolated development API

This Worker and D1 database are reserved for the Wimbrooke Next development app.

- Worker name: `wimbrooke-next-api-dev`
- Worker URL: `https://wimbrooke-next-api-dev.wimbrooke-investments-pvt-ltd.workers.dev`
- D1 database: `wimbrooke-next-dev`
- D1 database ID: `1ae45ed4-6eee-43f6-b42a-8b73f05b5f6c`
- Production database: not bound and must never be added here.

## Implemented authentication foundation

- Canonical roles: `admin`, `manager`, `accountant`, and `worker` (Cashier in the UI).
- Passwords use PBKDF2-HMAC-SHA-256 with a random per-user salt and 210,000 iterations.
- Session bearer tokens are 256-bit random values; only SHA-256 token digests are stored in D1.
- Sessions expire after 12 hours and explicit logout revokes the current session.
- Login errors do not disclose whether a username exists; five failed attempts per identifier in a rolling 15-minute window are throttled.
- First administrator creation is protected by a one-time setup marker and an out-of-band `SETUP_TOKEN` secret.
- Cashier branch is stored on the staff account; no branch-selection API is exposed for cashiers.
- No default password, staff account, production credential, or live record is seeded.

## Deployment

- Exact Pages preview origin is configured in `ALLOWED_ORIGINS`.
- The isolated D1 auth schema migration `0002_dev_auth.sql` is applied and marked in `app_schema_migrations`.
- The development Worker is deployed and its workers.dev hostname is enabled.
- The preview app uses the development Worker as its API base.
- Set the `SETUP_TOKEN` secret out of band before first-admin setup. Never commit it.

Only authentication endpoints are implemented. Business APIs remain unavailable until their route contracts and permissions are implemented and tested. Do not connect production.
