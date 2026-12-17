# Administrator orders and vouchers offline cache — phase 32

Implemented on `native-apk-live-production-fresh`.

## Behaviour
- Keeps the existing administrator-only, read-only Orders & Vouchers screen and branch selector.
- After a successful authenticated branch-state refresh, saves that branch's purchase orders and vouchers in the app's encrypted offline workspace preferences.
- When the device is offline, displays the last saved records for the selected branch and the saved timestamp.
- If an online refresh fails but a previous cache exists, displays that cache with an explicit stale-data warning.
- If no cache exists for the selected branch, clearly says no saved records are available.
- Switching branches loads only that branch's own cache.

## Safety
- Offline viewing only. No receiving, authorizing, rejecting, deleting, clearing or stock/wallet mutations were added.
- Cached data is labelled as potentially outdated; it is not presented as current server state.
- No background sync is needed because this is read-only reference data; the next explicit online refresh replaces the cache.

## Verification
- Read the updated Kotlin source back from GitLab and confirmed encrypted cache key/storage, offline fallback, saved timestamp, online cache refresh and existing read-only label.
- No production API was called during development; no live records changed.
- No Gradle compile, APK build or device test has been performed.
