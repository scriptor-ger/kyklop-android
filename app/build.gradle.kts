// Build configuration of the app module: SDK levels, version, signing, legal notice and dependencies.

import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.screenshot)
}

android {
    namespace = "de.moritzclauss.kyklop"
    // Compose 1.13 requires at least Android 37.1 (a minor API release).
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "de.moritzclauss.kyklop"
        minSdk = 31
        targetSdk = 37
        // Increases with every shipped Android version; independent of the iOS build number.
        versionCode = 22
        // User-visible version matching MARKETING_VERSION of the iOS app, so the same feature set carries the
        // same number. Android-only releases of the same iOS version get an additional digit (0.78.1), see
        // IOS_SYNC.md.
        versionName = "0.93"

        // Legal notice: builds with this application ID (official releases, F-Droid) open the legal notice on
        // the website, so no provider details are part of the source code. Builds with a different
        // application ID (forks) show it in the app with the values from legal.properties (ignored by Git,
        // template legal.properties.example); a missing value shows a placeholder.
        val legalNoticeURL = "https://moritzclauss.de/impressum".takeIf { applicationId == "de.moritzclauss.kyklop" }
        buildConfigField("String", "LEGAL_NOTICE_URL", legalNoticeURL?.let { "\"$it\"" } ?: "null")
        val legal = Properties().apply {
            rootProject.file("legal.properties").takeIf { it.exists() }?.reader(Charsets.UTF_8)?.use { load(it) }
        }
        listOf("NAME", "ADDRESS_LINE_1", "ADDRESS_LINE_2", "ADDRESS_LINE_3", "ADDRESS_LINE_4", "EMAIL", "PHONE").forEach { key ->
            val value = legal.getProperty("KYKLOP_LEGAL_$key")
            val literal = value?.trim()?.let { "\"" + it.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" } ?: "null"
            buildConfigField("String", "LEGAL_$key", literal)
        }
    }

    // Signing only happens in GitHub Actions (.github/workflows/release-apk.yml), where the keystore comes
    // from an encrypted secret. Locally, Android Studio signs; the keystore is never part of the repository.
    val keystorePath = System.getenv("KYKLOP_KEYSTORE_FILE")
    if (keystorePath != null) {
        signingConfigs.create("release") {
            storeFile = file(keystorePath)
            storePassword = System.getenv("KYKLOP_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KYKLOP_KEY_ALIAS")
            keyPassword = System.getenv("KYKLOP_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    androidResources {
        localeFilters += listOf("de", "en")
        generateLocaleConfig = true
    }

    // No encrypted dependency list in APK or bundle: only Google could read it, and F-Droid requires it to be
    // absent.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Preview screenshots rendered on the JVM, without an emulator (./gradlew updateDebugScreenshotTest).
    experimentalProperties["android.experimental.enableScreenshotTest"] = true

    testOptions {
        // android.jar methods (e.g. Build.VERSION) return default values in JVM tests instead of throwing.
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    // Requires an installed JDK 21 (Android Studio ships one); no toolchain download, as F-Droid builds
    // must not fetch tools during the build.
    jvmToolchain(21)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.datastore.preferences)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.okhttp.coroutines)
    debugImplementation(libs.androidx.compose.ui.tooling)

    screenshotTestImplementation(libs.screenshot.validation.api)
    screenshotTestImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
