# New Wimbrooke App Architecture

## Decision

Build a modular web application for Cloudflare Pages with a separately versioned Cloudflare Worker API and an isolated development D1 database. This is a new application, not a rewrite deployed over the existing production Worker.

## Repository layout

```
app/
  index.html
  src/
    app.js
    styles.css
    core/
      api.js
      session.js
      navigation.js
      connectivity.js
      local-db.js
      outbox.js
      sync.js
    modules/
      pos/
      inventory/
      customers/
      suppliers/
      payments/
      transfers/
      accounting/
      payroll/
      documents/
      reports/
      notifications/
api/
  worker.js
  routes/
  domain/
  repositories/
  auth/
  migrations/
tests/
  contracts/
  browser/
docs/
```

## Application boundaries

- The Pages app owns presentation, navigation, responsive layout, and local offline experience.
- The Worker API owns authentication, authorization, business validation, idempotency, audit events, and authoritative writes.
- D1 development database is separate from the production database. Migrations are versioned and reviewed.
- Browser local storage is not the authoritative business database. Use IndexedDB for durable offline records and an explicit outbox.
- No production API URL, token, secret, customer data, staff data, or financial records are copied into the new app repository.

## Frontend foundation

- Plain ES modules initially; avoid adding a framework or dependencies before the app's actual needs are clear.
- Central API client attaches the current session token, parses structured errors, and distinguishes network failure from HTTP 401/403/409.
- Session manager does not auto-sign-in. It restores an existing valid local session only under the agreed session policy; explicit sign-out is required to end the session.
- Role-aware navigation is a convenience only. Every protected action is authorized again by the Worker.
- Connectivity indicator is informational. A failed request is not automatically treated as a successful offline write.
- IndexedDB stores branch-scoped snapshots, pending commands, provisional receipt snapshots, and sync metadata.
- Outbox commands carry a stable idempotency key, actor, role, assigned branch, creation time, schema version, and payload.
- Sync acknowledges and removes an item only after a confirmed server result. Conflicts and authorization failures remain visible and are not silently discarded.

## API foundation

- Separate route modules by domain; share authentication, branch scope, validation, audit and error handling.
- Rebuild endpoint contracts from the deployed Worker and verify each action before implementing it.
- Do not reuse the old monolithic Worker wholesale: the repository snapshot differs from the active deployed source.
- Do not make schema changes until the staff-role/accountant discrepancy and migration history are resolved.
- Use optimistic concurrency for shared workspace changes and idempotency for replayable cashier commands.

## Release environments

1. Local development with synthetic fixtures.
2. Isolated Cloudflare Pages preview and isolated Worker/D1 resources.
3. Role-by-role and online/offline acceptance testing.
4. Production cutover only after explicit user approval and a separate migration/rollback plan.

## Initial implementation order

1. App shell, API error contract, session abstraction and role navigation.
2. IndexedDB schema and durable outbox.
3. Authentication endpoints and first-admin setup.
4. POS catalogue, assigned-branch cashier workspace, sale creation and provisional receipts.
5. Payment verification, virtual balances and safe replay.
6. Receipt rendering/printing independent of canvas `toDataURL`.
7. Remaining business modules and reports.
