plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Release signing and versioning (docs: RELEASING in CLAUDE.md).
// The upload key never lives in the repo: CI decodes it from secrets, a laptop points at
// ~/.android-keys. Each value comes from a Gradle property or the environment variable beside it.
fun setting(property: String, env: String): String? =
    providers.gradleProperty(property).orElse(providers.environmentVariable(env)).orNull?.takeIf { it.isNotBlank() }

val keystorePath = setting("decoKeystore", "DECO_KEYSTORE")
val releaseSigned = keystorePath != null && file(keystorePath).exists()

// versionCode: the commit count of HEAD (monotonic on main; CI checks out full history), unless
// -PversionCode / DECO_VERSION_CODE says otherwise. versionName: -PversionName / DECO_VERSION_NAME
// (CI: the vX.Y.Z tag), else 0.1.<versionCode>.
val commitCount = providers.exec {
    commandLine("git", "rev-list", "--count", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().toIntOrNull() ?: 1 }.orElse(1)
val appVersionCode = setting("versionCode", "DECO_VERSION_CODE")?.toInt() ?: commitCount.get()
val appVersionName = setting("versionName", "DECO_VERSION_NAME") ?: "0.1.$appVersionCode"

// Push (FCM) and crash reports (Crashlytics) turn on only with a Firebase config: drop the
// project's google-services.json here (app/). Without it the build is the same, the app uses its
// local notifications (features/notifications) and reports no crashes. The Firebase SDK is always
// compiled, so CI checks that code too.
// Crashlytics' plugin stamps each build with an id, and in a release build (R8) uploads its
// mapping.txt to Firebase (authenticated by the config's API key, no service account), so a
// tester's crash shows a deobfuscated stack.
val fcmConfig = file("google-services.json").exists()
if (fcmConfig) {
    apply(plugin = libs.plugins.google.services.get().pluginId)
    apply(plugin = libs.plugins.crashlytics.get().pluginId)
}

android {
    // Mirrors the iOS bundle id cx.deco.ios.
    namespace = "cx.deco.android"
    // Compose 1.13 (BOM 2026.11) needs API 37.1.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "cx.deco.android"
        minSdk = 26
        targetSdk = 37
        // Debug stays at versionCode 1, so any branch's debug build installs over any other
        // (adb install -r refuses a downgrade); release gets the real one below.
        versionCode = 1
        versionName = appVersionName

        // The deco.chat server (same default as iOS). Point a build elsewhere with
        // `./gradlew assembleDebug -PdecoChatOrigin=http://10.0.2.2:8787` (local wrangler).
        val origin = providers.gradleProperty("decoChatOrigin").getOrElse("https://chat.decocms.com")
        buildConfigField("String", "CHAT_ORIGIN", "\"$origin\"")
        // navigation.deep-links: the App Links' host (AndroidManifest.xml, verified by the server's assetlinks.json).
        manifestPlaceholders["chatHost"] = origin.substringAfter("://").substringBefore("/").substringBefore(":")
        // True when this build carries a Firebase config (FCM push); see fcmConfig above.
        buildConfigField("boolean", "FCM", fcmConfig.toString())
    }

    signingConfigs {
        if (releaseSigned) {
            create("upload") {
                storeFile = file(keystorePath!!)
                storePassword = setting("decoKeystorePassword", "DECO_KEYSTORE_PASSWORD")
                keyAlias = setting("decoKeyAlias", "DECO_KEY_ALIAS") ?: "upload"
                keyPassword = setting("decoKeyPassword", "DECO_KEY_PASSWORD") ?: storePassword
            }
        }
    }

    buildTypes {
        debug {
            versionNameSuffix = "-debug"
            // Crash reports: off in debug builds (an agent's crash on an emulator is not a tester's),
            // except after the debug-only test crash turns them on (debug/CrashTestReceiver).
            manifestPlaceholders["crashReports"] = "false"
        }
        release {
            manifestPlaceholders["crashReports"] = "true"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the upload key (a PR, a laptop) the release build still runs, R8 and all,
            // signed with the debug key so it installs on an emulator. CI refuses to publish that.
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // The in-app language picker (system.i18n) needs every language in the install:
    // a Play bundle split by language would ship only the device's.
    bundle {
        language { enableSplit = false }
    }

    testOptions {
        unitTests.all {
            // CI logs show why a test failed, causes and suppressed exceptions included.
            it.testLogging {
                events("failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                showCauses = true
                showStackTraces = true
            }
        }
    }

    lint {
        // No lint-vital pass on release builds: ci.yml already runs lintDebug on every PR.
        checkReleaseBuilds = false
        warningsAsErrors = false
        abortOnError = true
    }
}

// car.app: Android Auto's templated messaging app (features/car, src/car). Templated messaging is beta:
// Play takes it on internal and closed testing (alpha), and rejects a build that declares it on open
// testing (beta) or production. On (gradle.properties `decoCarApp=true`): src/car adds the
// CarAppService and the `template` automotive_app_desc to every variant. Off (-PdecoCarApp=false):
// notifications-only Android Auto, as before. scripts/play.mjs promote reads this flag at the build's
// commit and refuses to put a car-app build on beta or production. README › Android Auto.
val carApp = providers.gradleProperty("decoCarApp").map { it.toBoolean() }.getOrElse(false)

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.outputs.forEach { it.versionCode.set(appVersionCode) }
    }
    if (carApp) {
        onVariants { variant ->
            variant.sources.manifests.addStaticManifestFile("src/car/AndroidManifest.xml")
            variant.sources.res?.addStaticSourceDirectory("src/car/res")
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.browser)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.work.runtime)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.crashlytics.ndk)
    implementation(libs.webrtc)
    implementation(libs.mlkit.selfie)
    implementation(libs.car.app)
    implementation(libs.car.app.projected)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)

    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
}
