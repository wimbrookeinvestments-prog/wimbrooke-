# Wimbrooke Native Android App

This is the start of the native Android application (Jetpack Compose), separate from the web/PWA frontend.

## Backend boundary
- API base URL is the existing production Enterprise API: `https://wimbrooke-enterprise-api.wimbrooke-investments-pvt-ltd.workers.dev/`.
- No API deployment, database migration, or production data modification is performed by this Android project.
- Authentication uses the existing `POST /api/auth/login` endpoint.
- Do not test with real staff credentials in automated builds.

## Device support
- Minimum Android version: Android 6.0 (API 23).
- Compose layouts use available width constraints and adapt to compact and expanded screens.
- Build target: Android 15 (API 35), Java 17.

## Current milestone
- Native Kotlin/Jetpack Compose launcher and sign-in screen.
- Retrofit client for the original Enterprise API.
- Encrypted local session storage foundation.
- This is a foundation only; role dashboards, complete API contracts, Room offline storage, sync, receipt printing, and device-size acceptance tests remain to be implemented before release.

## Build
Open this directory in Android Studio and build the `app` debug variant. A Gradle wrapper and CI APK artifact job will be added as the build pipeline is finalized.
