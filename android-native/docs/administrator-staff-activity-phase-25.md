# Administrator staff register and activity — phase 25

Implemented on `native-apk-live-production-fresh`.

## Native screen
- Connected Administrator Dashboard → Staff & Activity to the verified administrator-only endpoints:
  - `GET /api/admin/staff`
  - `GET /api/admin/activity`
- Displays staff full name, username, role, branch, active status and email.
- Displays recent audit events with action, staff identity, branch, record type/ID, timestamp and available details.
- Separate STAFF and ACTIVITY views, refresh action and Back to Administrator Dashboard.
- Requires a validated network connection; staff and audit records are not presented as live while offline.

## Safety boundary
- This first native screen is read-only. It does not create accounts, reset passwords, change roles/branches, deactivate or delete staff.
- The production API supports those mutations, but they require dedicated confirmation and validation flows. Deletion is permanent and must preserve historical records; the server protects the last active administrator and prevents deleting the signed-in admin.
- No production API was called during development and no live staff or audit records were changed.

## Verification
- Kotlin source was read back from GitLab and checked for the administrator route, both endpoint paths and the screen function.
- No Gradle compile, APK build or device test has been performed.
