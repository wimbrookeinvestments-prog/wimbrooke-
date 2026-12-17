# Role-specific Reports & Analytics contract — phase 5

Read-only review of the production Worker and production client source backup on `native-apk-live-production`. No production endpoint was called.

## Reports & Analytics access

- The production navigation explicitly permits the Accountant role to open the `reports` tab.
- Manager navigation also includes the branch Reports tab.
- The standard Reports & Analytics screen reads the application-state `sales` and `orders` collections. Its daily sales report filters completed sales by date range and branch; voided sales are excluded.
- The production report UI offers filtered PDF and Excel exports. The existing report layout and export contents must be preserved when implemented natively.
- The native manager/accountant view must scope displayed data to the signed-in user's assigned branch. It must not offer an all-branches selector to either role.

## Separate Administrator-only accounting reports

The following routes explicitly reject non-admin roles with HTTP 403:

- `GET /api/admin/accounting/bootstrap`
- `GET /api/admin/accounting/reports`
- `GET|POST|DELETE /api/admin/accounting/final-reports`

These routes provide chart-of-accounts, journals, trial-balance, financial statements and saved final report operations. They must not be used by the Accountant Reports & Analytics screen.

## Standard application state access

- `GET /api/state` requires authentication and rejects the cashier (`worker`) role.
- The production Worker permits other authenticated roles to read the legacy application state.
- `PUT /api/state` is not a general report-write route. For non-admin/non-manager roles it only accepts a restricted subset of keys, and report viewing must remain read-only.
- Native reports must not modify application state, sales, orders, stock, balances or journals.

## Native implementation guardrails

1. Implement a read-only Reports & Analytics screen for Manager and Accountant using the standard report data, not the Administrator-only accounting endpoints.
2. Restrict the visible report rows and filters to the signed-in user's assigned branch.
3. Exclude voided transactions from sales totals, matching production filtering.
4. Preserve the existing production PDF/Excel report content and presentation; do not claim parity until compared.
5. If the source data cannot be refreshed, clearly label any cached snapshot and its last-saved status. Never show cached figures as current server figures.
6. No production API calls, writes, APK builds or device tests were performed during this review.
