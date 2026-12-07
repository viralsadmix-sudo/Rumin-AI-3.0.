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

    kotlinOptions {
        jvmTarget = "17"
    }

    defaultConfig {
        applicationId = "com.ruminai.app"
        minSdk = 23
        targetSdk = 35
        versionCode = 30
        versionName = "3.0.30"
    }

    // A release APK must always use the persistent release key.
    // Never silently fall back to Android's debug certificate: doing so
    // creates APKs that cannot update an installation signed by the release key.
    val releaseKeystorePath = System.getenv("RUMIN_KEYSTORE_FILE")
        ?: throw GradleException("Release signing is required: RUMIN_KEYSTORE_FILE is missing.")
    val releaseKeystore = file(releaseKeystorePath)
    if (!releaseKeystore.isFile) {
        throw GradleException("Release signing is required: keystore file does not exist at $releaseKeystorePath.")
    }

    val releaseStorePassword = System.getenv("RUMIN_KEYSTORE_PASSWORD")
        ?: throw GradleException("Release signing is required: RUMIN_KEYSTORE_PASSWORD is missing.")
    val releaseKeyAlias = System.getenv("RUMIN_KEY_ALIAS")
        ?: throw GradleException("Release signing is required: RUMIN_KEY_ALIAS is missing.")
    val releaseKeyPassword = System.getenv("RUMIN_KEY_PASSWORD")
        ?: throw GradleException("Release signing is required: RUMIN_KEY_PASSWORD is missing.")

    signingConfigs {
        create("release") {
            storeFile = releaseKeystore
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPassword
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Official sherpa-onnx Android AAR is downloaded and SHA-256 verified in CI.
    // For a local build, place the official v2.0.3 AAR at app/libs/sherpa-onnx-2.0.3.aar.
    implementation(files("libs/sherpa-onnx-2.0.3.aar"))
    testImplementation("junit:junit:4.13.2")
}
