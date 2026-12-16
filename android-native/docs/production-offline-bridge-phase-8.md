# Native parity phase 8 — existing offline bridge contract

Reference: source-observed production client in `backups/cloudflare/wimbrooke-enterprise-api-live-2026-12-11.js` on the read-only reference branch. This is a native implementation contract, not permission to change the live Worker.

## Existing production offline bridge surface

The production client looks for `window.WimbrookeOffline` and uses these methods:

### Sign-in and secure session
- `isOnline()`
- `restoreOfflineSession(identifier, password)` — JSON string containing saved `user` and `token`, or null.
- `saveSession(userJson, token)`
- `readSession()`
- `saveOfflineAccess(identifier, password, userJson, token)`
- `clearSession()`
- `scheduleNotificationCheck()`

Online sign-in saves both the authenticated session and offline access. Offline sign-in is permitted only when a valid saved offline identity/session exists on that device. The production client describes offline access as available for up to seven days. Network failure does not by itself invalidate an existing saved session. Explicit sign-out clears credentials but preserves the staff/branch-scoped pending outbox.

### Scoped local data and outbox
- `queueScopedChange(branch, operation, entityType, recordId, payloadJson, baseRevision)`
- `pendingScopedOutbox(branch, limit)` — JSON array of queued entries, including `id`, `entityType`, `recordId`, and `payload`.
- `acknowledgeScopedMutation(branch, mutationId, confirmedRevision)`
- `cacheScopedApiResponse(branch, path, responseJson)`
- `getScopedApiResponse(branch, path)`

Workspace edits queue a scoped `update` mutation for entity `workspace`, record `pos-state`, with payload containing `state`, `updatedAt`, and `baseline`. On successful online save, the client only acknowledges the matching outbox row if its latest queued state still equals the state confirmed by the server. Revision conflicts are fetched and reconciled by comparing local and remote changed keys; overlapping divergent keys stop the save and require reload/review.

Branch-transfer history is cached under its exact API path and branch. Offline reads use that scoped cached response and show a clear message if the section has never been cached.

### Notifications and connectivity
- `pollNotificationsNow()` — invoked while app is visible during the five-second notification polling cycle.
- Online and visibility-change events trigger a notification refresh.

### Important checkout boundary
The current production cashier submit function does not itself enqueue a sale in the generic workspace outbox. It posts to `POST /api/cashier/sales`; when the request fails due to a network error and the native bridge exists, it propagates the error rather than claiming success. The checkout guard blocks offline completion when no native bridge exists. Therefore:
- A locally queued cart or generic `pos-state` mutation is not a completed sale.
- Do not reuse the workspace state outbox to replay a sale.
- Do not mark an Ecocash, bank/swipe, direct deposit or other unverified payment as paid while offline.
- An official receipt number and completed receipt must come from the server's accepted sale response.
- Any future offline sale feature needs its own explicit, durable, cashier-and-branch-scoped pending-sale record, stable idempotency key, replay/reconciliation rules, and clear pending/unverified state. It must not debit stock, wallets, credit balances or journals locally before authoritative server acceptance.

## Native Android implementation checklist

- [ ] Implement the above bridge semantics in Kotlin storage/service layers, with encrypted credentials and encrypted staff/branch-scoped outbox.
- [ ] Keep the current seven-day offline access limit aligned with production; do not extend it silently.
- [ ] Preserve queued work across explicit sign-out while clearing credentials; only the same authorized staff identity may resume its work.
- [ ] Keep workspace state mutations separate from business transactions.
- [ ] Implement branch-scoped cached API responses with endpoint allow-listing and account/branch isolation.
- [ ] Add revision-aware sync, exact-match acknowledgement, retry/backoff, and explicit conflict presentation.
- [ ] Poll notifications at the production five-second interval only while appropriate; pause or reduce work while hidden/offline.
- [ ] Define a separate cashier sale outbox only after the server's payment verification/replay behavior is fully specified. Until then, checkout remains online-only and an unconfirmed request remains unconfirmed.
- [ ] Add tests for offline sign-in expiry, wrong account, branch isolation, process restart, duplicate sync, conflict, sign-out with pending changes, and network loss during checkout.
- [ ] Verify all native printer and Bluetooth bridge calls against the original production contract.

No production endpoint was called. No live code, data, or settings were changed. No APK build was started.
