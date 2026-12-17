# Wimbrooke Android wrapper

This is a separate Android project for the existing Wimbrooke web application:
https://wimbrooke-enterprise-api.wimbrooke-investments-pvt-ltd.workers.dev/

It is not a replacement backend. It must continue using the existing live sign-in, roles, APIs and production records. No Cloudflare Worker or D1 database changes are made by this branch.

## Current implementation
- Responsive Android WebView pointed at the existing Wimbrooke URL.
- Main-frame load failures dismiss the splash and offer a retry instead of leaving the app stuck on the loading screen; external navigation is limited to HTTP/HTTPS links.
- Launcher icon and splash use the supplied original WP logo image embedded as an Android raster resource.
- Encrypted local session and PBKDF2 offline-credential storage; startup fails closed rather than falling back to plaintext if Android encrypted storage cannot initialize.
- Branch-scoped local outbox and API-response cache methods used by the current web app.
- PDF download/open bridge.
- Bluetooth permission results are returned to the hosted web app; paired-device discovery and printer connection are bridged.
- Thermal receipts are rendered from the hosted receipt HTML and rasterized to standard 384-dot (58mm), 576-dot (80mm), or 832-dot (110mm) widths before ESC/POS output.
- Separate manual-only GitHub Actions workflow; pushes do not start APK builds.

## Important before release
The original logo is embedded for the Android launcher icon and splash. The sign-in page logo is part of the existing hosted web app and is not changed by this wrapper branch. The sign-in and scoped offline queue/cache bridge names and data contracts have been inspected against the live web-app JavaScript. The wrapper bridge still requires full compile and device compatibility testing. The Android bridge exposes both live web-app bridge names for offline storage and Bluetooth, including the expected `printReceipt` call. Bluetooth printer compatibility, 58/80/110mm receipt fidelity, offline login/sync, and PDF behavior still require compile and device testing before release. The wrapper splash/icon does not alter the sign-in page hosted by the existing web app.

## Build environment
JDK 17, Android SDK platform 35 and Gradle 8.9. The workflow is manual-only and has not been run. No APK has been built yet.
