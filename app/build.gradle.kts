plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ruminai.app"
    compileSdk = 35

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }

    defaultConfig {
        applicationId = "com.ruminai.app"
        minSdk = 23
        targetSdk = 35
        versionCode = 33
        versionName = "3.0.33"
    }

    // Pull-request builds do not receive release secrets. Use debug signing only
    // for CI validation; main-branch releases require the existing private key.
    val releaseKeystorePath = System.getenv("RUMIN_KEYSTORE_FILE")
    val releaseKeystore = releaseKeystorePath?.takeIf { it.isNotBlank() }?.let { file(it) }
    signingConfigs {
        create("release") {
            if (releaseKeystore != null && releaseKeystore.exists()) {
                storeFile = releaseKeystore
                storePassword = System.getenv("RUMIN_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RUMIN_KEY_ALIAS")
                keyPassword = System.getenv("RUMIN_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = if (releaseKeystore?.exists() == true) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = false
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
