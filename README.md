# Wimbrooke Android wrapper

This is a separate Android project for the existing Wimbrooke web application:
https://wimbrooke-enterprise-api.wimbrooke-investments-pvt-ltd.workers.dev/

It is not a replacement backend. It must continue using the existing live sign-in, roles, APIs and production records. No Cloudflare Worker or D1 database changes are made by this branch.

## Current implementation
- Responsive Android WebView pointed at the existing Wimbrooke URL.
- Launcher icon and splash use a proportion-matched Android vector recreation of the supplied WP logo. The original uploaded JPG is not embedded as a raster resource.
- Secure local session and PBKDF2 offline-credential storage.
- Branch-scoped local outbox and API-response cache methods used by the current web app.
- PDF download/open bridge.
- Bluetooth permission, paired-device discovery, connection and HTML-to-bitmap receipt raster output bridge.
- Separate manual-only GitHub Actions workflow; pushes do not start APK builds.

## Important before release
The uploaded logo is currently reproduced as an Android vector drawable; the original uploaded raster file is not embedded yet. The wrapper's bridge contracts still need a full compatibility audit against the live web-app JavaScript. Bluetooth printer compatibility, 58/80/110mm receipt fidelity, offline login/sync, and PDF behavior require compile and device testing before release. The wrapper splash/icon does not alter the sign-in page hosted by the existing web app.

## Build environment
JDK 17, Android SDK platform 35 and Gradle 8.9. The workflow is manual-only and has not been run. No APK has been built yet.
