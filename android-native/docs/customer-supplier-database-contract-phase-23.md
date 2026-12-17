# Customer and supplier database contract review — phase 23

Source reviewed: production Worker backup `backups/cloudflare/wimbrooke-enterprise-api-live-2026-12-11.js` on the read-only reference branch `native-apk-live-production`. This review is based on the actual `GET /api/pos/state` and `PUT /api/pos/state` handlers and the original Customer Database / Supplier Database UI code.

## Data scope

- Customer records are branch-scoped in `branchCustomers[branch]`. The POS-state GET projection places the selected branch's list in `state.customers`.
- Supplier records are shared in `state.suppliers`; the branch projection retains this shared array.
- Sales and purchase-order history are retained separately from the customer/supplier profiles. Customer sales history is matched by customer ID or case-insensitive customer name. Supplier purchase-order links are matched by supplier ID or case-insensitive supplier name.
- The native customer and supplier screens must not combine branch customer arrays or silently move records between branches.

## Customer behavior from production UI

- Customer fields: ID, name, phone, email, address, balance, active state, creation/update timestamps.
- New IDs use `CUST-` plus an uppercase UUID fragment; existing IDs must never be regenerated during edits.
- Names are required and duplicate names are rejected case-insensitively within the selected branch.
- Customer sales count and sales total are derived from non-voided sales. Outstanding balance is displayed from the stored customer balance.
- Deactivation/activation is an admin-only toggle.
- Permanent deletion is admin-only and blocked if any sale links to the customer by ID or name, or if the customer has a non-zero balance. Deactivation is the safe alternative.

## Supplier behavior from production UI

- Supplier fields: ID, name, contact, phone, email, address, catalogue, balance, active state, creation/update timestamps.
- New IDs use `SUP-` plus an uppercase UUID fragment; edits preserve existing IDs.
- Supplier records are shared, not branch-specific.
- Deactivation/activation is admin-only.
- Permanent deletion is admin-only. The original UI warns that linked purchase orders, vouchers and balances remain as historical records; deletion removes only the supplier profile. Native implementation should preserve this exact history boundary and require explicit confirmation.

## Server write contract and concurrency

- GET requires an authenticated session. Cashier projection is deliberately restricted; administrators and managers receive a selected-branch projection.
- PUT requires an authenticated administrator or manager. Cashiers receive 403.
- PUT requires a valid state object, a valid active branch, and the exact `expectedUpdatedAt` revision. A stale or missing revision returns 409. Payloads over 800 KB return 413.
- PUT merges the incoming state with the stored shared state, preserves branch-scoped maps, and writes customer changes only to `branchCustomers[activeBranch]`. Supplier changes are written through the shared `suppliers` field.
- The handler checks that the selected branch exists, but the reviewed code does not visibly verify that a manager's assigned branch matches `incoming.activeBranch`. Do not expose manager customer/supplier editing until this authorization gap is resolved.
- The native app must fetch a fresh state + revision before editing, preserve the complete projected state, submit with the matching revision, and on 409 reload and ask the user to review/reapply. Never blind-retry or overwrite a newer state.

## Native implementation boundary

- Administrator-only customer and supplier management is suitable for online implementation using the verified state contract.
- Do not allow cashier offline edits to these shared records.
- Offline browsing may be added only from an encrypted, branch-scoped snapshot and must be visibly labelled as last-saved data.
- Do not claim a save until the server returns success. Do not locally update balances or alter linked sales/orders/vouchers.
- No endpoint was called during this review. No live records were changed and no APK was built.
