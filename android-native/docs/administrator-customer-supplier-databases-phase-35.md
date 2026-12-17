# Administrator customer and supplier database views — phase 35

- Added native administrator-only Customer Database and Supplier Database screens.
- Customer records are fetched for the currently selected branch and cached separately per branch in encrypted offline preferences.
- Supplier records are fetched from the shared supplier projection and cached separately as shared data.
- Both screens support text search and display profile fields and active status.
- Customer view derives linked non-voided sale count and sales total from the returned branch sales projection.
- Offline views show the local saved timestamp and clearly state that data is not live.
- Screens are read-only. No customer/supplier profile, balance, sale, order or voucher mutation is available.
- Manager editing remains disabled because the reviewed production state handler did not visibly enforce manager assigned-branch authorization.
- Source readback verified the screen, admin-only route, cache scopes, offline label and absence of PUT operations.
- No production endpoint called, no live records changed. No compile, APK build or device test performed.
