# Native thermal receipt output over Bluetooth and USB — Phase 2

Branch: `native-apk-live-production-fresh`

## Added
- Added direct ESC/POS raster receipt output using the currently connected native printer transport.
- Receipt output includes the Wimbrooke logo drawable, configured company name/address/phone/cell/TIN, receipt identifier, date, branch, cashier, customer details, line items, quantities, unit prices, line totals, subtotal, payment legs, total, status, provisional warning, and configured footer.
- Receipt bitmap width follows saved paper setting (58mm, 80mm, 110mm, or A4 width).
- Added a THERMAL PRINT action to the current receipt preview and cashier history receipt preview.
- Retained SAVE RECEIPT PDF and ANDROID PRINT as separate alternatives.
- Thermal action reports bytes sent to the connected printer, not guaranteed physical paper output.

## Important limitations
- Uses ESC/POS raster command `GS v 0`; support depends on printer firmware accepting this common raster command.
- Bluetooth transport currently targets Bluetooth Classic SPP. BLE GATT printer protocols are not implemented.
- USB transport currently targets USB Host bulk OUT endpoints. USB serial adapters and vendor-specific interfaces may need model-specific support.
- Thermal receipt rendering is newly rasterized to preserve the logo and receipt information, but exact visual parity with the PDF/production receipt has not been confirmed.
- The 58/80/110mm and A4 choices determine the output bitmap width; A4 thermal output may not be supported by a given receipt printer.

## Verification
- Read back the committed source and confirmed thermal receipt action is wired in both receipt previews, while PDF and Android system printing remain available.
- No Gradle compilation, APK build, emulator/device test, or physical printer test has been run.
- No production API, Worker, database, or business records were changed.
