# Administrator staff account creation — phase 40

## Implemented
- Added a staff-account creation form to the existing Administrator → Staff & Activity screen.
- Fields: username, full name, optional email, temporary password, assigned branch, and role.
- Roles offered match the inspected production contract: worker, manager, accountant, admin.
- Username input is normalized to lowercase and restricted to the production-supported character set and maximum length; submission validates the 3–32 character rule.
- Full name and branch are required. Password is sent only to the authenticated production endpoint; the native client does not generate or store a password hash or staff ID.
- Submits POST /api/admin/staff with bearer authentication and the documented request fields.
- Offline creation is blocked and clearly identified as requiring the production server.
- HTTP 409 is shown as a duplicate username/email conflict. Other server errors remain visible.
- After a successful response, the form clears and the screen refreshes the staff register and activity feed.

## Safety boundaries
- No account was created during implementation; the production endpoint was not called.
- Existing staff records and audit history were not changed.
- No edit, deactivate, or permanent-delete controls were added in this phase.
- No APK build, Gradle compilation, or device test was run.
