plugins {
 id("com.android.application")
 id("org.jetbrains.kotlin.android")
 id("org.jetbrains.kotlin.plugin.compose")
 id("com.google.gms.google-services")
}

val releaseKeystorePath = System.getenv("WIMBROOKE_RELEASE_KEYSTORE_PATH")
val releaseStorePassword = System.getenv("WIMBROOKE_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = System.getenv("WIMBROOKE_RELEASE_KEY_ALIAS")
val releaseKeyPassword = System.getenv("WIMBROOKE_RELEASE_KEY_PASSWORD")
val hasReleaseSigning = listOf(
 releaseKeystorePath,
 releaseStorePassword,
 releaseKeyAlias,
 releaseKeyPassword
).all { !it.isNullOrBlank() }

android {
 namespace = "zw.co.wimbrooke.nativeapp"
 compileSdk = 35
 defaultConfig {
  applicationId = "zw.co.wimbrooke.investments.wp"
  minSdk = 23
  targetSdk = 35
  versionCode = 1
  versionName = "1.0.0"
  buildConfigField("String", "API_BASE_URL", "\"https://wimbrooke-enterprise-api.wimbrooke-investments-pvt-ltd.workers.dev/\"")
 }
 if (hasReleaseSigning) {
  signingConfigs {
   create("release") {
    storeFile = file(releaseKeystorePath!!)
    storePassword = releaseStorePassword
    keyAlias = releaseKeyAlias
    keyPassword = releaseKeyPassword
   }
  }
 }
 buildTypes {
  getByName("release") {
   isMinifyEnabled = false
   if (hasReleaseSigning) {
    signingConfig = signingConfigs.getByName("release")
   }
  }
 }
 buildFeatures { compose = true; buildConfig = true }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
}
dependencies {
 val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
 implementation(composeBom)
 androidTestImplementation(composeBom)
 implementation("androidx.activity:activity-compose:1.10.0")
 implementation("androidx.core:core-splashscreen:1.0.1")
 implementation("androidx.compose.ui:ui")
 implementation("androidx.compose.ui:ui-tooling-preview")
 implementation("androidx.compose.material3:material3")
 implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
 implementation("androidx.work:work-runtime-ktx:2.10.0")
 implementation("androidx.security:security-crypto:1.1.0-alpha06")
 implementation("com.squareup.okhttp3:okhttp:4.12.0")
 implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
 implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
 implementation("com.google.firebase:firebase-messaging")
 debugImplementation("androidx.compose.ui:ui-tooling")
}
