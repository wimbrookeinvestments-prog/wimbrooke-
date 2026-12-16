# Wimbrooke Native Android

This Android application is a native implementation of the existing live Wimbrooke Investments POS & ERP system.

## Source of truth

- Live production application: the existing Wimbrooke web application and its deployed Enterprise API.
- Production API base URL: https://wimbrooke-enterprise-api.wimbrooke-investments-pvt-ltd.workers.dev/
- Existing production database and business records remain authoritative and unchanged.
- The native app must use the existing API contracts; it must not create a replacement backend or database.

## Product requirements

- Native Android UI built with Kotlin and Jetpack Compose. Do not wrap the website in a WebView.
- Match the production application's screens, role navigation, permissions, business rules, payment methods and workflows.
- Preserve Administrator, Manager, Accountant and Cashier experiences.
- Cashier branch is assigned by the account; no cashier branch picker.
- Administrator branch selection remains available and opens POS Catalogue after selection.
- Support a wide range of Android phones and tablets with adaptive layouts.
- Support online and offline work, durable local storage, safe idempotent synchronization and usable offline receipts.
- Keep electronic payments pending verification when they cannot be verified online.
- Preserve the live system's data and existing users.

## Strict production boundary

Development and APK builds must never deploy a Worker, run a production migration, alter production data, or replace the live web system. Production is the API and behavior reference only.

## Implementation approach

Rebuild the Android client from a clean native application foundation. Use the production UI and deployed API behavior as the acceptance reference. Implement and verify each role and workflow before calling the APK complete.
