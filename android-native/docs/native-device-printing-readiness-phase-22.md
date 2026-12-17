# Native device printing readiness — phase 22

Reference review: production printer contract in `android-native/docs/production-receipt-printing-phase-9.md`, current native Android Gradle configuration and manifest on `native-apk-live-production-fresh`.

## Findings

- The production client has two optional device integrations: a built-in printer bridge and a Bluetooth printer bridge. It also offers system/USB printing fallback.
- The current native app has Android's platform print/PDF path, but its manifest currently declares only INTERNET and ACCESS_NETWORK_STATE. It does not declare Bluetooth scan/connect permissions or legacy Bluetooth permissions.
- The native project targets SDK 35 and supports Android API 23+. A complete Bluetooth implementation therefore needs version-aware permission handling:
  - Android 12/API 31+: runtime BLUETOOTH_SCAN and BLUETOOTH_CONNECT permissions, with scan permission behavior selected deliberately.
  - Android 6–11/API 23–30: legacy BLUETOOTH and BLUETOOTH_ADMIN declarations, plus the location permission required for classic Bluetooth discovery on applicable OS versions.
- The current project has no native Bluetooth adapter/discovery/connect/print implementation in MainActivity.kt. The existing menu entry alone is not evidence that a printer can be discovered or used.
- The original production bridge contract specifies discovery, device listing, connect/disconnect, status/capability checks and text/image printing. It does not, by itself, establish the exact printer command dialect, pairing behavior, device compatibility or paper-feed/cut behavior for arbitrary printers.

## Safe implementation boundary

1. Do not request Bluetooth permissions until the user opens the Bluetooth Devices feature and the app is ready to perform the corresponding operation.
2. Do not report a printer as connected based only on a paired-device list; verify the active Bluetooth socket/session.
3. Do not claim successful printing until the write operation completes and the printer integration returns a success result.
4. Preserve Android system print and PDF export as separate fallback/output paths.
5. Do not invent an ESC/POS dialect or assume all Bluetooth printers accept the same text/image payload. Confirm the supported printer protocol/device family before implementing the transport.
6. Do not add Bluetooth permission declarations or runtime prompts as a side effect of unrelated offline, cashier or report work.
7. Verify discovery, connect/disconnect, permission denial, reconnect and actual receipt output on supported Android devices before claiming completion.

## Status

This is a source-readiness review only. No Bluetooth permission was added, no device was scanned or connected, no printer was contacted, no production endpoint was called, no live data changed, and no APK was built.
