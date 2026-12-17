# Verified production API contracts — phase 7

Read-only review of `backups/cloudflare/wimbrooke-enterprise-api-live-2026-12-11.js` on the reference branch `native-apk-live-production`. This review did not call production APIs or change live records.

## Purchase orders

The source stores purchase orders under `state.branchOrders[branch]` in the shared POS state. The inspected server exposes the goods-receipt action:

- `POST /api/admin/orders/:id/receive` accepts `{ branch, quantity }`.
- Session required. Admin and manager only. A manager may receive only for their assigned branch.
- Quantity must be finite, positive and no more than 100000. Branch must exist.
- Order must exist in that branch and be PAID or PARTIALLY_RECEIVED. Received quantity cannot exceed remaining quantity.
- The order must match an active STOCK catalogue item (by itemId when present, otherwise case-insensitive item name). Otherwise the server returns 409; it does not create an inventory item.
- On success, server updates branch stock, received quantity and order status (PARTIALLY_RECEIVED or RECEIVED), adds a branch journal record, persists shared POS state with an optimistic updated_at check, and audits the action. A concurrent update can return 409.

The production UI also references `POST /api/admin/orders/clear` and `DELETE /api/admin/orders/:id`, but these exact route handlers were not found in the inspected Worker source. Do not wire those destructive actions into the native app based only on the UI calls. The UI permits deleting only PENDING_APPROVAL orders and says approved/paid orders remain for audit; clearing a register says balances/vouchers are unchanged. These semantics need a verified server route before implementation.

## Payment vouchers

Voucher data is stored in `state.branchVouchers[branch]`. The reviewed server exposes:

- `POST /api/admin/vouchers/:id/reject` — admin only. Requires valid branch and a voucher in PENDING_AUTHORIZATION. Sets REJECTED, records rejecting user/time and a reason (max 300 chars), persists using an optimistic updated_at guard and writes an audit record. A stale state returns 409.
- `POST /api/admin/vouchers/:id/authorize` — admin only. Requires valid branch, a PENDING_AUTHORIZATION voucher, valid positive amount, supported currency (USD/ZWG/ZIG) and payment mode (CASH, ECOCASH, BANK / SWIPE, DIRECT DEPOSIT). The server checks the selected branch wallet has enough funds, deducts the amount, marks voucher PAID, updates a linked purchase order to PAID when found, adds a branch journal entry, persists with an optimistic concurrency guard and audits the operation. Insufficient funds or stale state returns 409.
- The production UI references `POST /api/admin/vouchers/clear` and `DELETE /api/admin/vouchers/:id`, but these exact handlers were not found in the inspected Worker source. Do not implement these destructive controls until their server contracts are verified.
- The UI locally creates a pending voucher when a purchase order is approved, but that local UI action is not proof of a separate server endpoint. Native approval must not create a fake voucher or alter wallet balances offline.

## Payroll

The inspected production source contains a payroll tab and payroll-period calculations/rendering over `state.employees`. The reviewed Worker source did not expose a dedicated `/api/admin/payroll` route. Treat payroll records and payroll mutations as unverified until the complete save/load path and authoritative persistence mechanism are located. Do not invent a payroll API or present locally calculated values as server-approved payroll.

## Native implementation boundary

- Keep order receipt and voucher authorization/rejection online-only and server-confirmed. Never queue these actions as completed offline.
- On ambiguous network outcomes, refresh the official branch state and reconcile before allowing another attempt.
- Receiving goods changes official stock and creates a journal entry; never simulate this locally.
- Voucher authorization deducts a real branch wallet balance; never imply a payment was made until the server confirms.
- Do not add destructive order/voucher delete or clear buttons until their backend routes are verified.
- Payroll is not ready for native implementation from this source review alone.
- No production API calls, data writes, APK build, compilation or device tests were performed.
