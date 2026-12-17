# Administrator staff management — phase 41

## Implemented
- Added staff account editing for full name, assigned branch, role, and optional password reset using authenticated PUT /api/admin/staff/:id.
- Added activate/deactivate controls using the documented active field. Deactivation revokes the staff member's sessions on the server.
- Added a separate confirmation dialog for activation, deactivation, and permanent deletion.
- Permanent deletion uses authenticated DELETE /api/admin/staff/:id. The confirmation explains that the login and sessions are removed while financial transactions and audit history are retained.
- Offline changes are blocked. Cached staff data remains read-only and cannot be used to make account changes.
- HTTP 409 protections are surfaced, including the server rule protecting the last active administrator and preventing self-deletion.
- Staff list refreshes after server-confirmed changes.

## Safety and verification
- No staff account was edited, activated, deactivated, or deleted during implementation.
- No production API mutation was called; no live records changed.
- Source was committed to the native Android development branch and readback checks are required before considering the phase complete.
- No APK build, Gradle compilation, or device test was run.
