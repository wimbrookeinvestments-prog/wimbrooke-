# Administrator accounting offline overview — phase 33

- Added encrypted, branch-scope-specific cache for the administrator accounting bootstrap response.
- Successful online refresh stores chart of accounts, recent journals, trial balance and summary counts.
- Offline open/refresh restores the saved data for the selected scope (including ALL) and displays its saved timestamp.
- Failed online refresh falls back to the saved copy with an explicit stale-data warning.
- Branch selection now triggers refresh for the newly selected scope.
- Accounting writes remain online-only. Journal draft creation is still blocked offline; cached figures are never represented as live balances.
- Source read back from GitLab confirms cache, offline restore, online save, stale label and branch refresh.
- No production endpoint was called; no live records changed. No compile, APK build or device test has been run.
