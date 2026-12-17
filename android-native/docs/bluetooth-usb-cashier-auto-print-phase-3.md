# Bluetooth / USB cashier auto-print and receipt controls — Phase 3

Branch: `native-apk-live-production-fresh`

## Wimbrooke preservation
- Existing Wimbrooke receipt generator, logo asset, company settings, receipt PDF layout, paper widths, payment details, and provisional/offline warning remain the source of receipt output.
- FX DEVELOPMENT contact details are printed only on the dedicated printer test slip; they do not replace Wimbrooke branding on customer receipts.

## Added
- Cashier auto-print switch on the POS screen. It is saved per cashier account and defaults OFF. When enabled, each newly accepted receipt is automatically sent to the currently connected Bluetooth Classic SPP or USB printer.
- If auto-print is enabled but no printer is connected, the cashier receives a clear warning; no false print-success message is shown.
- Cashiers can edit the printed receipt number from the new-sale receipt preview and from receipt history. The chosen display number is saved locally per cashier and original receipt ID, and is used for thermal printing, Android printing, and saved PDF output.
- Receipt number edits affect the printed/displayed number only. The original server transaction ID, sale payload, official server receipt ID, and financial record are not modified.
- A clearly labelled printer test section is available in Bluetooth Devices. The test slip identifies FX DEVELOPMENT and +263784552452, followed by Wimbrooke printer-test text. It is a test slip, not a customer receipt.

## Verification and limits
- Source changes were committed and read back from the GitLab working branch.
- No Gradle compilation, APK build, emulator/device test, or physical Bluetooth/USB printer test has been run.
- Auto-print requires a connected compatible printer and the cashier's switch to be ON. The first supported transport targets remain Bluetooth Classic SPP and USB Host bulk OUT with ESC/POS raster support.
- No production website, Worker, database, accounts, or business records were changed.
