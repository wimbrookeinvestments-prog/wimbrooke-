# Native parity phase 9 — receipt output and printer contract

Reference: production UI source backup on the read-only reference branch. This records the existing receipt and printer behavior to preserve in the native application.

## Receipt preview and settings

- Production preview is titled **Professional Receipt Preview** and shows branch and configured paper width.
- Per-branch receipt settings merge with company defaults. Supported widths are **58mm, 80mm, 110mm and A4**; invalid settings fall back to 80mm.
- Receipt header includes logo, configured company name/address/phone/cell/TIN.
- Receipt body includes official receipt number, date/time, cashier, customer, optional address, item descriptions, quantities, units, unit prices and line totals, subtotal, total, each payment leg, and credit balance due/payment history where applicable.
- An offline provisional receipt must be visibly marked **PROVISIONAL — NOT SERVER VERIFIED · NOT A FINAL POSTED RECEIPT**. Never present a local provisional receipt as a completed sale.
- Administrator-only receipt settings are available from receipt preview.

## Printing routes observed

### Built-in printer
Production checks `window.WimbrookePosPrinter`:
- `getCapabilities()` returns JSON including `builtInPrinter` and may indicate `sunmiConnecting`.
- `printText(receiptText)` prints formatted receipt text when available.
- `printImage(imageBase64)` prints a rendered receipt image when available.
- Result JSON is checked for `ok`, `status`, or `error`.

### Bluetooth printer
Production checks `window.WimbrookeBluetooth`:
- `getStatus()`
- `isSupported()`
- `hasPermissions()`
- `requestPermissions()`
- `startDiscovery()`
- `getDevices()`
- `connect(address)`
- `disconnect()`
- `printText(receiptText)`
- `printImage(imageBase64)`

Bluetooth discovery polls the device list while scanning; it stops after a bounded scan window. Connection status is refreshed after connect/disconnect. The native UI must preserve permission prompts and clear feedback for unsupported devices, missing permission, scanning, connecting, connection failure and successful print.

### Other output
- Production can fall back to system/USB print when no built-in or connected Bluetooth printer is available.
- Receipt/PDF output must preserve the original receipt layout, company branding, TIN and configured paper width; do not silently substitute a simplified receipt if original rendering fails.
- PDF/document exports are distinct from thermal printing and must remain available as their own actions.

## Native implementation checklist

- [x] Implement native receipt PDF generation and use that same PDF as the source for Android system printing and rasterized ESC/POS thermal output. Exact visual parity remains pending side-by-side rendered checks.
- [x] Load per-branch receipt settings from the branch-scoped cached POS snapshot and preserve 58/80/110mm and A4 widths (source-level; visual parity still needs comparison).
- [ ] Built-in printer capability detection/output is not implemented; the native APK uses Bluetooth Classic SPP and USB/OTG transports.
- [x] Implement Android 12+ Bluetooth permission request and paired-device list, connect/disconnect, and ESC/POS receipt raster printing. Discovery is intentionally limited to devices already paired in Android Settings; no active scan is implemented.
- [x] Implement USB host device listing, permission request, bulk OUT connection and ESC/POS receipt raster printing.
- [x] Preserve Android system print-service fallback and honest connection/transfer error states.
- [x] Keep receipt reprint server-authorized and online-only; official receipts are reprinted through the authenticated Worker endpoint.
- [x] Clearly label offline provisional receipts and electronic-tender verification-pending receipts; never allocate an official receipt number locally.
- [ ] Verify printer output on actual supported Android devices before claiming it works.

No printer was connected or tested. No production endpoint was called. No live system changes or APK build were made.


## Source recheck — 2026-12-17

`NativePrinterSupport.kt` and `MainActivity.kt` were re-read. The native code now includes Bluetooth Classic SPP connections to paired devices, USB host bulk-output transport, ESC/POS test print, thermal printing of the generated receipt PDF via monochrome raster commands, Android PrintManager output, and auto-print after a receipt is accepted when enabled. The auto-print path reports data transfer, not confirmed paper output. No printer was connected, no print was physically verified, and no Gradle build/device test was run. The original production built-in printer bridge is not part of this native transport implementation.


## Follow-up source verification — 2026-12-17

- The offline cashier outbox now sets `offlinePendingVerification=true` whenever an offline sale contains an electronic tender leg (anything other than CASH or CREDIT). The deployed Worker uses this flag to keep those funds out of branch wallet balances until a manager/administrator verifies the payment. Cash and credit-only offline sales do not set the flag.
- The local provisional receipt explicitly identifies electronic payments as `PAYMENT VERIFICATION PENDING · NOT SERVER VERIFIED`.
- This closes a native client contract gap found by comparing `app/src/core/cashier.js` and the deployed Worker sale handler with the native outbox payload. No Worker change was made.
- Source was read back after commit. Still no Gradle build, emulator/device test, side-by-side PDF rendering, or physical printer test.
