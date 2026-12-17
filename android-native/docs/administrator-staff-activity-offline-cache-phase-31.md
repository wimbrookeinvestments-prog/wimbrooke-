# Administrator Staff & Activity — Offline Cache (Phase 31)

## Scope
The administrator-only Staff & Activity screen now retains the most recently fetched staff register and recent audit activity in the app's encrypted offline workspace preferences.

## Behaviour
- A successful online refresh of `GET /api/admin/staff` and `GET /api/admin/activity` updates the encrypted local copies.
- When the device has no validated network, the screen opens from those saved copies instead of blocking the entire screen.
- If a live refresh fails, the screen falls back to the saved copies.
- The UI clearly labels the data as an offline saved-device copy and warns that it may be out of date.
- The screen remains read-only. Offline cache contents are not treated as live server state and no staff or audit records are created, edited, deleted, or synchronized from this cache.
- If no successful online load has ever populated the cache, the screen explains that no saved records are available yet.

## Security and limitations
- The existing encrypted `offlineCachePrefs` store is used.
- This cache is local to the app installation and is not a replacement for server authorization or audit history.
- The cached information can be stale until a successful online refresh.
- No production API was called during this source change; no live records were modified.

## Verification status
- GitLab source read-back confirmed the offline cache path, encrypted preference usage, visible offline label, and unchanged live endpoints.
- Gradle compilation, APK build, emulator/device testing, and offline/online runtime testing have not yet been performed.
