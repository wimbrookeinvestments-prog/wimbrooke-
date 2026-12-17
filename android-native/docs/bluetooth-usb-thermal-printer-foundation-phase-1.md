# Native Bluetooth and USB thermal printer foundation

Branch: `native-apk-live-production-fresh`

## Included in this phase
- Added a native printer screen reachable from the existing Bluetooth Devices menu for administrator and cashier roles.
- Bluetooth Classic SPP connection using the standard serial-port profile UUID.
- Displays already-paired Bluetooth devices; Android Bluetooth settings handles pairing.
- USB Host device listing and permission request, then selects a bulk OUT endpoint and opens the USB interface.
- ESC/POS test output with explicit “data sent” wording; it does not claim physical paper output was confirmed.
- Optional Bluetooth and USB Host manifest features. Android 12+ uses the Nearby Devices connect permission for paired-printer access; legacy Bluetooth permissions are capped at API 30. No Bluetooth discovery or location permission is needed because the screen lists already-paired devices only.
- Existing Android system print/PDF flow remains unchanged.

## Compatibility limits
This is a first transport foundation for standard ESC/POS SPP and USB bulk-output devices. It is not universal printer support. Printers using BLE-only GATT, proprietary Bluetooth protocols, non-ESC/POS command languages, USB serial bridges, or vendor-specific USB interfaces may need additional drivers/profiles.

## Not yet completed
- Routing the actual Wimbrooke receipt PDF/raster output through the connected Bluetooth/USB transport.
- BLE printer protocols and proprietary vendor drivers.
- Physical testing across printer models and Android versions.

## Verification
- Read back the new Kotlin source, route, and manifest from GitLab.
- Confirmed source contains RFCOMM SPP connection, USB bulk transfer, test-print action, and menu route.
- No APK build, Gradle compile, emulator/device test, physical printer test, or production API/data changes were performed.
