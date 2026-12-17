# Native Android branch transfers — implementation notes

## Implemented in source
- Uses the production `GET /api/branch-transfers` history endpoint.
- Uses production `POST /api/branch-transfers` with `fromBranch`, `toBranch`, and `lines: [{itemId, quantity}]`.
- Cashier and manager source branch is fixed to the signed-in user's assigned branch. Administrator can select a source branch. Destination must be another branch.
- Transfer draft supports multiple stock/non-stock goods and quantities.
- Only admin and destination-branch accountant can confirm/reject an in-transit transfer, matching the production client role rules. Rejection requires a reason.
- Administrator can archive completed/rejected transfers. Archive retains the server record/audit trail.
- Transfer history is cached in encrypted local preferences, scoped by user ID, role, and assigned branch. When offline, the screen can show that cached history.
- Create, receive, reject, and archive are online-only. No stock movement is locally finalized or queued offline.
- POS catalogue filtering remains saleability-aware; transfer-eligible goods are kept in a separate list so non-stock/internal goods do not become cashier-saleable items.

## Not yet verified
- No Gradle build, APK build, emulator test, or physical-device test has been run.
- Endpoint payloads and fields are based on the production client source; runtime response compatibility still requires authorized build/device verification.
- Transfer creation refreshes the transfer history. The POS branch stock snapshot is not yet explicitly refreshed inside this screen after sending.


## Follow-up source-parity corrections
- Rechecked the archived production client: completed/rejected transfer archive is administrator-only and unavailable for IN_TRANSIT records; the native controls follow that rule.
- Production transfer item selection excludes SERVICE entries. Native transfer catalogue now excludes SERVICE/SERVICES while retaining stock and supported non-stock/internal goods.
- After a successful create, the sending branch POS snapshot is refreshed. After receive, the destination branch snapshot is refreshed; after rejection, the source branch snapshot is refreshed. This mirrors the production client’s stock refresh behavior.
- The destination field is normalized through a Compose effect when the source branch changes; it is no longer mutated directly during composition.
- Still not build- or device-verified. Do not treat this as runtime confirmation.
