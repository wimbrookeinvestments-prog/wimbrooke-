# Currency and exchange rate offline reference — phase 34

- POS branch snapshots now include a local saved-at timestamp in encrypted offline storage.
- The administrator Currency & Exchange Rate screen displays an explicit offline label and timestamp when showing a cached rate.
- If no saved timestamp is available, it says the rate is not verified.
- Updating the exchange rate remains online-only; the existing server write guard is unchanged.
- Read-back verification confirmed timestamp storage, safe timestamp lookup, offline label and online-only save guard.
- No production endpoint called, no live rate changed. No compile, APK build or device test performed.
