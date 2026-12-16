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

- [ ] Recreate the exact receipt content and formatting in native UI/PDF output.
- [ ] Load per-branch receipt settings and preserve 58/80/110mm and A4 widths.
- [ ] Implement built-in printer capability detection and text/image output.
- [ ] Implement Bluetooth permission, discovery, device list, connect/disconnect and text/image printing.
- [ ] Preserve system/USB print fallback and honest printer error states.
- [ ] Keep receipt reprint server-authorized and online-only.
- [ ] Clearly label any future offline provisional receipt; never allocate an official receipt number locally.
- [ ] Verify printer output on actual supported Android devices before claiming it works.

No printer was connected or tested. No production endpoint was called. No live system changes or APK build were made.
