# Live Offline, Sync, and UI Data Contracts

**Reference:** deployed Cloudflare Worker `wimbrooke-enterprise-api`, version `86e875f5-4602-431f-82b7-92b0295939c1`, inspected 2026-12-16. This is a behavior inventory for the isolated rebuild branch, not a claim that every offline path is currently reliable.

## Offline sign-in and session
- Offline sign-in is allowed only after the staff account has first signed in online on that device.
- The deployed client uses the native `window.WimbrookeOffline` bridge to save a session and verify an offline credential. The offline credential is not treated as a replacement for initial online verification.
- Online sign-in stores the returned token and user; app startup waits for the application shell before entering the workspace.
- On reconnect, the client validates the session through `GET /api/auth/me`. A 401/403 clears the local auth token and returns to sign-in.
- Explicit sign-out checks for pending branch-scoped outbox work before clearing the local session. Pending work must remain recoverable and reconcile only after the same account signs in.
- User requirement for the rebuild: no automatic sign-in. Keep the user signed in until explicit sign-out, while still enforcing secure server session expiry.

## Branch-scoped workspace cache
- Online workspace startup reads `GET /api/pos/state`; branch-scoped refreshes use `GET /api/pos/state?branch=...` and revision checks use `GET /api/pos/revision?branch=...`.
- The client caches the branch-scoped API response through the native offline bridge. Offline startup retrieves that cached response for the signed-in user's assigned branch.
- A worker/cashier is forced to the account's assigned branch. The UI hides branch selection for workers and accountants; the administrator branch selector remains available.
- The Worker filters the cashier POS state to the assigned branch. Cashiers cannot overwrite the shared POS workspace state.
- Shared workspace changes are queued through the native scoped outbox as entity type `workspace`, record ID `pos-state`, with the previous revision and baseline state. Online writes use `PUT /api/pos/state` with `expectedUpdatedAt` and baseline state; HTTP 409 triggers conflict recovery rather than blind overwrite.
- A successful server save acknowledges only the queued payload that exactly matches the state confirmed by that request. A newer local edit must remain queued.

## Cashier offline sales and provisional receipts
- Cashier offline sales are stored in a local queue keyed by staff identity and assigned branch. Each item has a stable `clientRequestId`, original payload, creation time, and provisional receipt snapshot.
- A provisional receipt can be opened and reviewed offline. It is labelled as pending sync; electronic payments are additionally labelled as pending payment verification.
- On reconnect, queued sales are posted to `POST /api/cashier/sales` with `Idempotency-Key: clientRequestId`.
- If any payment leg is electronic/non-cash/non-credit, the replay payload includes `offlinePendingVerification: true`. The cashier must not treat that electronic payment as verified merely because the sale was queued.
- The client removes/acknowledges a queued sale only after the server returns a successful response containing a confirmed sale. Failed or incomplete responses retain the queue item for reconciliation.
- Cashier history merges confirmed server sales with provisional local receipts while avoiding duplicate rows using the client request ID.
- Receipt void/edit/reprint are separate authenticated server actions; offline provisional receipts must not be represented as server-confirmed receipts.
- Acceptance requirement for rebuild: stable IDs, durable queue persistence, idempotent replay, explicit payment-verification state, receipt continuity, and no queue deletion on network failure.

## Notifications
- Notifications are cached locally for offline viewing.
- Read actions are queued locally (per user and branch) while offline and synchronized through `POST /api/notifications/read` when online.
- The deployed UI polls administrator live POS state and follow-up stock-request queues at approximately four-second intervals while visible. This is the observed cadence, not a requirement to poll every endpoint.
- Server-side notification visibility is role/category/branch filtered. Admin sees broad visibility; manager sees operational approvals/stock/orders within allowed branch scope; accountant sees Finance/Payroll for assigned branch; worker visibility is restricted to own/assigned-branch operational items.
- Rebuild must prevent duplicate notifications and cross-role/branch audience leakage.

## Role navigation observations
- `worker` is the cashier role. It has a dedicated cashier workspace; the main administrator navigation is hidden.
- Accountant mode is separate from admin and cashier. Branch selection is hidden/disabled for accountants and admin navigation is filtered.
- Admin starts without a selected branch and uses the branch selector. Preserve the requested behavior that after selecting a branch, admin lands on POS Catalogue.
- Accountant dashboard must remain a separate role workspace and must not be nested inside the Administrator dashboard.

## Payment and receipt safeguards
- The online cashier sale endpoint accepts a bounded list of sale lines and payment legs and requires an assigned cashier branch.
- Offline electronic payments are explicitly pending verification on replay; admin/manager verification logic checks the sale branch before processing.
- The rebuild must preserve all existing tender modes and virtual-wallet balances from the live POS state. Do not convert a pending electronic payment into cash or a verified payment to make offline totals appear settled.
- Receipt generation/printing should work from a persisted receipt snapshot and must not depend on a fragile canvas `toDataURL` path. Printing can be retried without duplicating the sale.

## Important limitation
This is source inspection, not an end-to-end offline test. The current implementation uses both a native offline bridge and browser local storage. The rebuild must test browser-only and installed-app contexts separately, including device restart, low storage, expired session, branch changes, multiple pending sales, partial sync failure, and reconnection during a sale.
