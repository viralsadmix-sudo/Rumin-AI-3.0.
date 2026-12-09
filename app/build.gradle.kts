plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ruminai.app"
    compileSdk = 35
    buildFeatures { buildConfig = true }
    testOptions { unitTests.isIncludeAndroidResources = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    defaultConfig {
        applicationId = "com.ruminai.app"
        minSdk = 23
        targetSdk = 35
        versionCode = System.getenv("RUMIN_VERSION_CODE")?.toIntOrNull() ?: 31
        versionName = System.getenv("RUMIN_VERSION_NAME") ?: "3.0.31"
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("RUMIN_KEYSTORE_FILE")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("RUMIN_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RUMIN_KEY_ALIAS")
                keyPassword = System.getenv("RUMIN_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            // CI supplies the existing private release keystore. Local builds retain
            // the previous debug-signing fallback when no release keystore is supplied.
            val keystorePath = System.getenv("RUMIN_KEYSTORE_FILE")
            // Pull-request builds do not receive release secrets. Use debug
            // signing only when the protected release keystore is absent.
            signingConfig = if (keystorePath.isNullOrBlank() || !file(keystorePath).isFile) {
                signingConfigs.getByName("debug")
            } else {
                signingConfigs.getByName("release")
            }
            isMinifyEnabled = false
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Bengali-script screenshot OCR; Tesseract 5 supports current Android/16 KB page sizes.
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    // Official sherpa-onnx Android AAR is downloaded and SHA-256 verified in CI.
    // For a local build, place the official v2.0.3 AAR at app/libs/sherpa-onnx-2.0.3.aar.
    implementation(files("libs/sherpa-onnx-2.0.3.aar"))
    testImplementation("junit:junit:4.13.2")
    // Provide a real JVM JSON implementation for local unit tests; Android SDK stubs throw "Method not mocked".
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
