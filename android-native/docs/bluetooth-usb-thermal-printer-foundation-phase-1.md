# Native Bluetooth and USB thermal printer foundation

Branch: `native-apk-live-production-fresh`

## Included in this phase
- Added a native printer screen reachable from the existing Bluetooth Devices menu for administrator and cashier roles.
- Bluetooth Classic SPP connection using the standard serial-port profile UUID.
- Displays already-paired Bluetooth devices; Android Bluetooth settings handles pairing.
- USB Host device listing and permission request, then selects a bulk OUT endpoint and opens the USB interface.
- ESC/POS test output with explicit “data sent” wording; it does not claim physical paper output was confirmed.
- Optional Bluetooth and USB Host manifest features. Android 12+ uses the Nearby Devices connect permission for paired-printer access; legacy Bluetooth permissions are capped at API 30. No Bluetooth discovery or location permission is needed because the screen lists already-paired devices only.
- Declares support for small, normal, large and extra-large Android screens, any screen density, and resizable activity windows. The native UI uses scrollable layouts so smaller displays can reach controls.

## Device and printer compatibility
- Android application minimum SDK is 23 (Android 6.0); compatible Android phones and tablets running Android 6.0 or later are the intended device range.
- Android system PrintManager remains available for printers exposed through an installed Android print service. This is the broadest route for printer brands and connection types for which the device has a compatible system print service.
- Direct raw output currently supports Bluetooth Classic SPP and USB Host bulk-OUT transports with ESC/POS-compatible printers.
- This is not a guarantee of every Android device or every printer. A device needs the relevant hardware/OS support; USB printing also needs USB Host/OTG capability and any required adapter/power.
- BLE-only GATT printers, proprietary Bluetooth protocols, USB serial bridges, vendor-specific USB interfaces, and non-ESC/POS command languages may require model-specific drivers/profiles. Wi-Fi/LAN direct raw printing is not included in this direct transport phase.
- Android system print services may expose additional printer types, depending on what the device manufacturer or printer vendor provides.

## Not yet completed
- Physical compatibility testing across Android manufacturers, OS versions, printer models, paper widths and connection adapters.
- BLE printer protocols and additional vendor-specific drivers.
- Validation of print darkness, feed, cutting and physical output on real printers.

## Verification
- Read back the Kotlin source, route and manifest from GitLab.
- Confirmed the source includes RFCOMM SPP connection, USB bulk transfer, test-print action and the existing menu route.
- Confirmed the manifest declares optional Bluetooth/USB Host features, Android 12+ connect permission, broad screen sizes, any-density support and resizable activity.
- No APK build, Gradle compilation, emulator/device test, physical printer test, CI run, or production API/data change was performed.
