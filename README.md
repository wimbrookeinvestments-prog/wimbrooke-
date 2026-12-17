# Wimbrooke Android wrapper

This project packages the existing Wimbrooke web application; it does not replace the web app or backend.

Production entry point:
https://wimbrooke-enterprise-api.wimbrooke-investments-pvt-ltd.workers.dev/

The Android wrapper is kept on the separate `android-apk-wrapper` branch. It must not modify the production Cloudflare Worker or D1 database.

## Build environment
- JDK 17
- Android SDK platform 35
- Gradle 8.9

Build with `gradle assembleDebug`. The GitHub Actions workflow is manual-only and does not build on every push.

## Release validation still required
Test online and offline sign-in with real authorized staff accounts, branch-scoped offline changes and sync, PDF downloads/opening, screen sizes/orientations, and Bluetooth printers (58/80/110mm). The current bridge must be verified against the live web app before release. Do not publish a release APK until styled receipt printing and offline sync have passed device testing.
