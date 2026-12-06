plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.gms.google-services")
}

android {
    namespace = "ir.aramisbeauty.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "ir.aramisbeauty.app"
        minSdk = 24
        targetSdk = 34
        versionCode = 59
        versionName = "1.6.35"
    }

    signingConfigs {
        create("release") {
            storeFile = file(System.getenv("KEYSTORE_FILE") ?: "keystore.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.drawerlayout:drawerlayout:1.2.0")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-messaging")
    implementation("io.coil-kt:coil:2.7.0")
    // v1.6.29: Cafe Bazaar's official in-app update SDK
    // (github.com/cafebazaar/BazaarUpdater). Its check binds to
    // Bazaar's own service; its update call deep-links into the
    // Bazaar app's page for this package. No APK is downloaded by
    // us — Bazaar rejects REQUEST_INSTALL_PACKAGES, so that
    // permission must never be added (see RemoteUpdate.kt).
    // v1.6.34: bumped 1.1.1 -> 1.2.0 for BazaarAutoUpdater.
    // NOTE: the README's dependency block says 1.2.1, but no such
    // tag exists on GitHub (latest real tag is 1.2.0; JitPack
    // 404s for 1.2.1). The 1.2.0 AAR was inspected directly:
    // BazaarAutoUpdater.getLastAutoUpdateState /
    // enableAutoUpdate exist, and getLastUpdateState /
    // updateApplication are unchanged, so no migration was needed.
    implementation("com.github.cafebazaar:bazaarUpdater:1.2.0")
}
