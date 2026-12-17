# Wimbrooke Android wrapper

This is a separate Android project for the existing Wimbrooke web application:
https://wimbrooke-enterprise-api.wimbrooke-investments-pvt-ltd.workers.dev/

It is not a replacement backend. It must continue using the existing live sign-in, roles, APIs and production records. No Cloudflare Worker or D1 database changes are made by this branch.

## Current implementation
- Responsive Android WebView pointed at the existing Wimbrooke URL.
- Secure local session and PBKDF2 offline-credential storage.
- Branch-scoped local outbox and API-response cache methods used by the current web app.
- PDF download/open bridge.
- Bluetooth permission, paired-device, connection and basic receipt-output bridge.
- Separate manual-only GitHub Actions workflow; pushes do not start APK builds.

## Important before release
The current launcher/splash drawable is a vector rendition of the WP mark. The uploaded original image still needs to be placed into the Android resources so the APK uses the exact source artwork. Bluetooth receipt output currently converts HTML to plain text; it is not yet a pixel-faithful rendering of the web receipt design. Device discovery, real printer compatibility, 58/80/110mm receipt fidelity, offline login/sync, and PDF behavior all require testing on Android devices before release.

## Build environment
JDK 17, Android SDK platform 35 and Gradle 8.9. The workflow is manual-only and has not been run. No APK has been built yet.
