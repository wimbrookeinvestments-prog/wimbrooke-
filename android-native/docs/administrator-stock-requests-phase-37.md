# Administrator stock requests — phase 37

- Connected Administrator Dashboard > Stock Requests to a dedicated native screen.
- Loads the selected branch's request list from the inspected production route GET /api/admin/stock-requests?branch=<branch>.
- Shows requester, item, quantity/unit, priority, reason, status, management note and creation time.
- Includes filters for ALL, PENDING, APPROVED, REJECTED, ORDERED and SUPPLIED.
- Saves a branch-scoped copy in encrypted offline preferences; offline view displays its timestamp and clearly says it is not live.
- This first native admin screen is deliberately read-only. Status changes, quantity changes, rejection/deletion, clearing approved requests, and stock movement are not performed.
- Read-back verified the admin-only route, production endpoint, branch cache, offline label, status filters and read-only notice.
- No production endpoint called, no live records changed. No compile, APK build or device test performed.
