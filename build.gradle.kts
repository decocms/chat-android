// AGP 9 compiles Kotlin itself (built-in Kotlin): no org.jetbrains.kotlin.android plugin.
// The compose and serialization plugins pin the Kotlin version from the catalog.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    // Applied by :app only when app/google-services.json exists (FCM push).
    alias(libs.plugins.google.services) apply false
    // Crashlytics: same condition (its build id + R8 mapping upload need the Firebase app).
    alias(libs.plugins.crashlytics) apply false
}
