# Verified production API contracts — phase 4

Source: read-only inspection of `backups/cloudflare/wimbrooke-enterprise-api-live-2026-12-11.js` on the existing `native-apk-live-production` source branch. This document records contracts confirmed in that source. It is not a claim that the Android app has implemented them.

## Payment vouchers

### Authorise a voucher
- `POST /api/admin/vouchers/:id/authorize`
- Administrator role only.
- Body: `{ "branch": "<active branch>" }`.
- Voucher must exist in that branch and have status `PENDING_AUTHORIZATION`.
- Validates positive amount, supported payment mode (`CASH`, `ECOCASH`, `BANK / SWIPE`, `DIRECT DEPOSIT`), currency (USD/ZWG/ZIG), and sufficient funds in the matching branch wallet.
- On success it debits the branch wallet, marks the voucher `PAID`, records authorizer/payment metadata, updates the linked purchase order to `PAID` when present, and writes a journal entry/audit record.
- Invalid branch: 400; missing voucher: 404; already processed or insufficient funds: 409; missing/unauthorized session: 401/403.
- This is an authoritative online financial action. Never simulate or finalize it offline.

### Reject a voucher
- `POST /api/admin/vouchers/:id/reject`
- Administrator role only.
- Body: `{ "branch": "<active branch>", "reason": "<optional reason>" }`.
- Only a voucher in `PENDING_AUTHORIZATION` can be rejected. Reason defaults to “Rejected by administrator” and is capped at 300 characters.
- Stores rejection actor/time/note and audit record. Revision-guarded write; on concurrent change returns 409 and client must refresh before deciding what happened.
- Rejection does not authorize payment or debit the wallet.

## Credit receipt payments
- `POST /api/admin/credit-receipts/:receiptId/payment`
- Administrator role only.
- Body fields: `amount`, `mode`, `requestId`.
- Amount must be positive and within the outstanding credit balance. Supported modes: `CASH`, `ECOCASH`, `BANK / SWIPE`, `DIRECT DEPOSIT`.
- `requestId` length 8–100; repeated request IDs return the prior payment as a duplicate-safe response.
- Receipt must exist and contain a CREDIT payment; linked customer record must exist and have sufficient customer balance. The endpoint reconciles the customer debt and payment records; do not treat a locally queued payment as completed before the server confirms it.
- Currency follows the original receipt (USD or ZiG). Overpayment, already-settled receipt, or inconsistent customer balance is rejected.

## Exchange rate
- `POST /api/admin/pos/exchange-rate`
- Administrator only. Body: `{ "rate": <positive number> }`.
- Accepted rate range: 0.01 through 100,000,000.
- Updates the POS ZiG-per-USD rate and currency settings, with a revision-guarded write and audit event. A 409 requires refetch/reconciliation, not blind retry.

## Branch document settings
- `GET /api/admin/document-settings` — administrator only; returns active branches plus per-branch business settings and banking settings.
- `PUT /api/admin/document-settings` — administrator only; body must select an active branch. Supported fields include phone, TIN, address, account name, bank name, USD/ZiG bank names and account numbers, and branch code (each text value capped at 500 characters).
- The GET handler has server-side table-initialization/default-seeding behavior. The native app must not use production GET endpoints as health probes or test calls. Only invoke this endpoint as part of the authenticated document-settings screen.

## Cashier receipt lifecycle

### Void a sale
- `POST /api/cashier/receipts/:receiptId/void`
- Assigned cashier (`worker`) only. Body requires a non-empty `reason` (trimmed and capped at 240 characters).
- Cashier can void only their own sale in their assigned branch. Already-voided sales are rejected.
- Server validates receipt lines and payment legs, restores stock and reverses the corresponding financial/customer effects, and records the void. This is an online authoritative operation; do not perform a local final void while offline.

### Edit a sale
- `POST /api/cashier/receipts/:receiptId/edit`
- Assigned cashier only; source validates non-empty lines (max 100) and payments (1–2). The full request/validation contract still needs a dedicated extraction before implementation.

### Reprint a receipt
- `POST /api/cashier/receipts/:receiptId/reprint`
- Cashier only; only a receipt in the caller's own sales history for their assigned branch is returned. This is an audited operation.

## Native implementation rules
- Keep financial and inventory actions server-authoritative. Offline mode may retain a clearly labelled local receipt/draft and queue supported idempotent operations, but must not fabricate authorization, payment verification, wallet changes, stock receipt, sale voiding, or official document numbers.
- Persist request IDs before sending idempotent payment/sales requests and reuse the same ID on retry.
- Preserve HTTP status and server error details (401, 403, 404, 409, 429); a conflict requires a fresh read and explicit reconciliation.
- All production inspection for this phase was source-only. No live production API request or write was made.
- These are contract notes only; no APK build/test is claimed by this commit.
