# Wimbrooke Native Android

Native Kotlin + Jetpack Compose client for the existing Wimbrooke production system.

- Package: `zw.co.wimbrooke.investments.wp`
- Production API base: `https://wimbrooke-enterprise-api.wimbrooke-investments-pvt-ltd.workers.dev/`
- Source branch: `native-apk-live-production-fresh`
- No WebView; this is a native Android application.
- Existing production Worker/database are not modified by Android source commits.

## Current implementation scope

The native source includes role-based screens and workflows for cashier checkout and sales history, branch operations, stock requests, documents and quotations/invoices, customer/supplier records, accounting, payroll, fixed assets, orders/vouchers, payment verification, saved reports, offline reference caches, and queued cashier sales. Offline queues are identity/branch scoped; only endpoints with a verified idempotency contract are automatically replayed. Other offline requests remain drafts or require manual reconciliation to avoid duplicate server records.

Branding source uses the Wimbrooke artwork for the launcher icon, Android splash screen, and sign-in screen. Receipt PDFs use the existing Wimbrooke logo and branch receipt settings. Bluetooth Classic SPP, USB bulk ESC/POS, and Android PrintManager paths are present; physical printer compatibility remains device-dependent.

## Build

A manual GitHub Actions workflow is available at `.github/workflows/android-apk.yml` and builds `:app:assembleDebug` with JDK 17 and Gradle 8.9. The workflow is deliberately manual; no APK build is started automatically during source development.

## Signed release build

The production GitHub Actions workflow builds a release APK using the existing permanent release keystore secrets and verifies the APK certificate fingerprint before publishing the artifact. Do not replace or regenerate the permanent key.

## Release verification status

Source commits and source read-back are not the same as a successful build or device test. Before release, run the manual build, resolve all compiler/dependency errors, install on supported Android devices, and verify each role, online/offline recovery, receipt/PDF output, Bluetooth/USB printing, notifications, and server-side payment/accounting behaviour. Firebase push delivery also depends on a valid Cloudflare Worker service-account secret. No physical printer test or production push-delivery test is implied by the presence of source code.

Do not deploy Worker changes or alter production business data as part of the Android build.
