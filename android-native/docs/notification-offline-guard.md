# Native Android notification offline guard

- Initial notification refresh now runs only when Android reports a validated internet connection.
- Manual refresh reports that notifications will update after connectivity returns instead of making a guaranteed-to-fail request while offline.
- The existing five-second polling continues only when the connection is validated.
- Mark-one-read and mark-all-read controls are disabled while offline.
- Cached notification rendering is not claimed: the current screen keeps already loaded rows in memory for the open screen only.

No server data, notification audience rules, or production records were changed.

Verification: source-level expected replacements were checked before commit. No APK build, compilation, emulator/device test, or production API call was performed.
