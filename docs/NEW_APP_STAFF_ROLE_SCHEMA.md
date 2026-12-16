# Staff role schema compatibility

## Verified production baseline

A read-only inspection of the production D1 `staff` table on 2026-12-16 returned this role constraint:

```sql
role TEXT NOT NULL CHECK(role IN ('admin','manager','worker'))
```

The deployed Worker staff creation and update handlers accept four role strings:

- `admin`
- `manager`
- `accountant`
- `worker`

This is a real schema/handler mismatch. The Worker can validate an accountant role, but the current table constraint rejects an INSERT or UPDATE that stores it. The staff creation UI must not report success if the database rejects the insert.

## Rebuild requirement

The new app's own backend schema must support all four roles from its initial schema and migration path. Keep role names canonical; the UI may display `worker` as Cashier and `admin` as Administrator, but must not store display labels.

Before any future production cutover, prepare and review a safe migration that rebuilds or otherwise safely replaces the SQLite CHECK constraint while preserving every staff row, foreign key, session relationship, index, and audit history. Validate the migration on a copy first. Do not run a schema change against production as part of this rebuild.

## Current implementation status

- The administrator form includes all four roles and calls the existing staff endpoint.
- The existing live D1 constraint means accountant creation is not verified and is expected to fail against the current production schema until a reviewed migration or compatible new backend is in place.
- The rebuild branch is isolated; this document does not change production data or schema.
