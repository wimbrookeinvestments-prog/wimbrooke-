# Administrator stock requests — phase 37

- Connected Administrator Dashboard > Stock Requests to a dedicated native screen.
- Loads the selected branch's request list from the inspected production route GET /api/admin/stock-requests?branch=<branch>.
- Shows requester, item, quantity/unit, priority, reason, status, management note and creation time.
- Includes filters for ALL, PENDING, APPROVED, REJECTED, ORDERED and SUPPLIED.
- Saves a branch-scoped copy in encrypted offline preferences; offline view displays its timestamp and clearly says it is not live.
- Online admin actions now support changing the request quantity and management note, and setting status to APPROVED, REJECTED, ORDERED or SUPPLIED through the inspected PATCH route. Server authorization and validation remain authoritative.
- These actions are disabled in offline mode. No local status is presented as server-confirmed.
- Permanent deletion and clearing completed requests are not included. Stock movement and payment are not performed by these request actions.
- Read-back verified the admin-only route, production endpoint, branch cache, offline label, status filters and read-only notice.
- No production endpoint called, no live records changed. No compile, APK build or device test performed.
