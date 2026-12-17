# Administrator Accounting & Finance reports — phase 39

- Connected Administrator Dashboard > Accounting & Finance to a dedicated native financial-report screen.
- Uses the inspected administrator route GET /api/admin/accounting/reports?branch=<scope>&from=<date>&to=<date>.
- Supports ALL-branches consolidated scope and individual active branches, plus a selectable date range.
- Displays server-reported income, expenses, net profit/loss, cash and bank movement, assets, liabilities, equity including current profit, account balances and detailed financial activity.
- Stores encrypted offline snapshots separately by branch scope and date range; offline display is explicitly marked saved/not live.
- Does not post journals, edit balances, or mutate financial records. Journal/account management remains in Ledgers & Accounts.
- Back returns to Administrator Dashboard.
- Source read-back confirmed the admin route, report API path, date-range inputs, branch/date-specific cache key, offline warning, summary metrics and detail section.
- No production endpoint called and no live financial records changed. No compile, APK build or device test performed.
