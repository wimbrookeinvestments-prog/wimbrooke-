# Isolated development API

This Worker and D1 database are reserved for the Wimbrooke Next development app.

- Worker name: `wimbrooke-next-api-dev`
- D1 database: `wimbrooke-next-dev`
- D1 database ID: `1ae45ed4-6eee-43f6-b42a-8b73f05b5f6c`
- Region hint: Western Europe
- Production database: not bound and must never be added here.

## Deploy gate

Before deploying, set `ALLOWED_ORIGINS` to the exact Pages preview origin. Deploy only this Worker with `api/wrangler.toml`. Do not use the legacy production Worker or its bindings.

The API currently exposes health/readiness checks only. Business/auth routes deliberately return 501 until their contracts, validation, and development-only fixtures are implemented. No production credentials or business records are present.
