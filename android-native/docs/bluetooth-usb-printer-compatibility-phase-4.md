# Bluetooth and USB printer compatibility hardening — Phase 4

## Scope
Bluetooth Classic paired-device printing and USB Host / OTG printing only. Wi-Fi/LAN printing is not included.

## Changes
- Bluetooth permissions now request only BLUETOOTH_CONNECT on Android 12+. The screen lists already-paired devices and does not perform discovery, so it no longer requests BLUETOOTH_SCAN. Older Android versions no longer get an unnecessary runtime location prompt for listing bonded devices.
- USB interface selection prefers the standard USB Printer interface class (class code 7) when present, then falls back to a generic bulk OUT interface for compatible ESC/POS printers.
- Removed unused USB permission receiver state and imports. Android's USB permission prompt remains the authority; after approval the cashier taps CONNECT again.
- The existing ESC/POS transport, test-print section, Wimbrooke receipt PDF raster output, FX DEVELOPMENT test-slip contact, and cashier auto-print controls remain in place.

## Compatibility boundary
- Bluetooth: paired Bluetooth Classic SPP printers.
- USB: Android USB Host devices exposing a bulk OUT endpoint, preferably the standard USB Printer class.
- ESC/POS is the initial print dialect. BLE-only devices, USB serial bridges, proprietary protocols, and printers requiring vendor-specific drivers may need model-specific support.
- A successful data transfer does not prove that paper physically printed.

## Verification
Source changes committed to `native-apk-live-production-fresh` and read back. No compilation, APK build, emulator/device validation, or physical printer test has been run. Production website, Worker, database, and records were not changed.
