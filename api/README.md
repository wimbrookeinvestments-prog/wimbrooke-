# Isolated development API

This Worker and D1 database are reserved for the Wimbrooke Next development app.

- Worker name: `wimbrooke-next-api-dev`
- D1 database: `wimbrooke-next-dev`
- D1 database ID: `1ae45ed4-6eee-43f6-b42a-8b73f05b5f6c`
- Production database: not bound and must never be added here.

## Implemented authentication foundation

- Roles are canonical: `admin`, `manager`, `accountant`, and `worker` (Cashier in the UI).
- Passwords use PBKDF2-HMAC-SHA-256 with a random per-user salt and 210,000 iterations.
- Session bearer tokens are 256-bit random values; only SHA-256 token digests are stored in D1.
- Sessions expire after 12 hours and explicit logout revokes the current session.
- Login errors do not disclose whether a username exists; five failed attempts per identifier in a rolling 15-minute window are throttled.
- The first administrator can only be created through `POST /api/setup/admin` with an out-of-band `SETUP_TOKEN` secret. The endpoint is one-time and returns a normal session.
- Cashier branch is stored on the staff account; no branch-selection API is exposed for cashiers.
- No default password, staff account, production credential, or live record is seeded.

## Deployment requirements

1. Apply `migrations/0001_dev_metadata.sql` and `migrations/0002_dev_auth.sql` to the isolated D1 database.
2. Set the Worker secret `SETUP_TOKEN` out of band before first-admin setup. Never commit it.
3. Set `ALLOWED_ORIGINS` to the exact preview origin: `https://rebuild-wimbrooke-next.wimbrooke-next-dev.pages.dev`.
4. Deploy only this Worker with `api/wrangler.toml`.
5. Set the preview app's `api-base` to the development Worker URL after deployment and test health/readiness before sign-in.

Only authentication endpoints are implemented. Business APIs remain unavailable until their route contracts and permissions are implemented and tested. Do not connect production.
