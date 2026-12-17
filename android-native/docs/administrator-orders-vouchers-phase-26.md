# Administrator orders and vouchers review — phase 26

Implemented on `native-apk-live-production-fresh`.

## Native screen
- Connected Administrator Dashboard → Orders & Vouchers.
- Loads selected branch state from authenticated `GET /api/pos/state?branch=...`.
- Reads `branchOrders[branch]` and `branchVouchers[branch]` from the returned production state.
- Supports branch switching, separate Orders/Vouchers views and manual refresh.
- Displays purchase-order item/reference/status/ordered and received quantities/unit cost/supplier/date.
- Displays voucher payee/reference/status/currency/amount/payment mode/linked purchase order/requester when present.
- Administrator-only route and Back to Administrator Dashboard.

## Safety boundary
- Review-only; no receive-goods, authorize, reject, delete or clear actions are exposed in this screen yet.
- Goods receiving updates stock and journals; voucher authorization deducts real wallet funds. Those operations must be explicit, online-only, server-confirmed actions with conflict handling.
- Unverified delete/clear server routes remain excluded.
- If offline, the screen reports that a live server refresh is required and does not present cached records as current.

## Verification
- Kotlin source was read back from GitLab and checked for the administrator route, POS-state endpoint, branch order/voucher data keys and read-only UI.
- No production endpoint was called during development; no live records changed.
- No Gradle compile, APK build or device test has been performed.
