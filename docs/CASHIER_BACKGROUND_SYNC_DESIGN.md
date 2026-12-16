# Cashier Background Sync: Safe Implementation Gate

**Branch:** `rebuild/wimbrooke-next`  
**Status:** design/audit only; no background credential or service worker is active.

## Verified current behavior

- `cashier.js` persists provisional cashier sales in the IndexedDB `outbox` store. Each sale carries a stable `clientRequestId`, assigned cashier/branch scope, and a receipt snapshot.
- `syncCashierSales(workspace, token)` replays pending sales in creation order through `POST /api/cashier/sales`, using the original idempotency key. It acknowledges a queue item only after the server returns a confirmed sale.
- `operations.js` persists stock requests, branch transfers, and supplier payment requests as local drafts. Its foreground sync reuses each draft's idempotency key and retains uncertain outcomes for reconciliation.
- The app invokes these sync functions at workspace entry and on the browser `online` event.
- The generic `sync.js` adapter registry currently has no registered adapters and is not the path used by these foreground sync functions.
- The app's API base is currently same-origin/blank in `app/index.html`. The app README records that the Pages preview has no dedicated new-app API Worker yet.
- There is no service-worker registration, Background Sync handler, or scoped background credential.

## Blocking dependency

Do not issue a background credential or add a worker that replays business writes until the isolated development API Worker is connected to the Pages preview. A service worker must never silently fall through to the legacy production Worker. The preview must use synthetic data and an isolated D1 database.

## Required design once the development API exists

1. **Narrow server capability:** issue a random high-entropy token only to a currently authenticated `worker` account with an assigned branch. Store only its digest. Bind it to staff ID, branch, originating normal-session hash, and an expiry no later than the parent session.
2. **Endpoint isolation:** accept the background token only on the cashier sale replay endpoint. Do not make it a general session token and do not allow workspace reads, branch changes, management actions, or other staff identities.
3. **Live authorization checks:** on every replay, confirm the token is unexpired and unrevoked, the staff account is active and still a cashier, and the assigned branch still matches. Reject tokens after staff deactivation or branch reassignment.
4. **Sign-out/revocation:** explicit sign-out revokes the token server-side when online and deletes its local copy even when offline. Logout must revoke tokens tied to that exact parent session, not every device belonging to the cashier.
5. **IndexedDB-only worker scope:** the service worker reads only `cashier-sale` records belonging to the matching staff/branch scope. It must ignore operation drafts, notifications, admin data, and all unknown command types.
6. **Safe replay:** send the original `clientRequestId` as the idempotency key. Delete a queued record only after a complete confirmed receipt response. Preserve network failures, 5xx responses, 409 conflicts, and ambiguous results for reconciliation.
7. **Payment integrity:** retain `offlinePendingVerification` for electronic payments created offline. A background replay must never convert pending electronic tender into cash, a wallet balance, or verified funds.
8. **Fallback:** when Background Sync is unavailable or not scheduled, retain the existing foreground sync on sign-in/reconnect. Browser/OS scheduling is best-effort; do not promise immediate execution while closed.
9. **Native app distinction:** if a native wrapper is used, assess its offline bridge/scheduler separately. Do not assume browser Background Sync runs inside the native container.

## Acceptance tests

- Token cannot call `/api/auth/me`, POS workspace, management, or any endpoint other than cashier sale replay.
- Token is rejected after parent-session logout, expiry, revocation, staff deactivation, role change, or branch reassignment.
- A cashier cannot replay another cashier's queue or a different branch's sale.
- Same idempotency key and same payload returns the original receipt; same key with changed payload returns 409.
- A queue item remains after network failure, server error, conflict, malformed response, or unknown outcome.
- Cash and electronic offline sales preserve the correct receipt and payment-verification states.
- App-closed replay is tested on supported Android browsers, while unsupported browsers continue foreground sync.
- All tests run against synthetic development data and the isolated development API Worker.
