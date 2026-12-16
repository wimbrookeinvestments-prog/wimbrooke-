# Wimbrooke Native Android

Fresh native Android application for the existing Wimbrooke production system.

- Source of truth: read-only Cloudflare production Worker backup in `backups/cloudflare/`.
- Production API: `https://wimbrooke-enterprise-api.wimbrooke-investments-pvt-ltd.workers.dev/`.
- UI: native Kotlin + Jetpack Compose. No WebView, Chrome Custom Tabs, or embedded website.
- This project is isolated from the existing prototype and does not deploy or modify the production Worker or its database.

## Development status

Initial clean scaffold. The production screen/API inventory and parity implementation are ongoing. Do not treat this scaffold as a complete APK.

## Build

Open `android-native` in Android Studio and build the `:app:assembleDebug` task. The CI pipeline will be configured after the native project and dependency versions are validated.
