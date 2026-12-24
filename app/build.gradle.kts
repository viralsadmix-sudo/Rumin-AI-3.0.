plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Supabase URL and publishable key are public mobile-client configuration, not secrets.
val ruminSupabaseUrl = providers.gradleProperty("ruminSupabaseUrl")
    .orElse(providers.environmentVariable("RUMIN_SUPABASE_URL"))
    .orElse("https://jzhrngxneitdbzqtxbdn.supabase.co")
    .get()
val ruminSupabasePublishableKey = providers.gradleProperty("ruminSupabasePublishableKey")
    .orElse(providers.environmentVariable("RUMIN_SUPABASE_PUBLISHABLE_KEY"))
    .orElse("sb_publishable_GP3dDb7FxN9we15tRGTvvg_O3bYH_Vx")
    .get()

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
        // Google Identity authorization support requires Android 7.0 (API 24) or newer.
        minSdk = 24
        targetSdk = 35
        // Package only the native ABI used by the Redmi Note 8 target.
        // This also filters unused JNI libraries from third-party AARs.
        ndk {
            abiFilters += "arm64-v8a"
        }
        versionCode = System.getenv("RUMIN_VERSION_CODE")?.toIntOrNull() ?: 34
        versionName = System.getenv("RUMIN_VERSION_NAME") ?: "3.0.34"
        buildConfigField("String", "RUMIN_SUPABASE_URL", "\"${ruminSupabaseUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
        buildConfigField("String", "RUMIN_SUPABASE_PUBLISHABLE_KEY", "\"${ruminSupabasePublishableKey.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
        // Legacy Apps Script Central Drive broker is disabled while Supabase is the temporary app memory backend.
        buildConfigField("String", "RUMIN_CENTRAL_BROKER_URL", "\"\"\"\"")
    }

    // Configure a release signer only when the protected keystore is present.
    // This lets PR jobs compile/test debug variants without release secrets.
    // Release tasks are separately guarded below and can never silently ship
    // an unsigned or debug-signed APK.
    val releaseKeystorePath = System.getenv("RUMIN_KEYSTORE_FILE")
    val releaseKeystore = releaseKeystorePath?.takeIf { it.isNotBlank() }?.let { file(it) }
    val releaseStorePassword = System.getenv("RUMIN_KEYSTORE_PASSWORD")
    val releaseKeyAlias = System.getenv("RUMIN_KEY_ALIAS")
    val releaseKeyPassword = System.getenv("RUMIN_KEY_PASSWORD")
    val releaseCredentialsReady = releaseKeystore?.isFile == true &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

    signingConfigs {
        create("release") {
            if (releaseCredentialsReady) {
                storeFile = releaseKeystore
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = if (releaseCredentialsReady) {
                signingConfigs.getByName("release")
            } else {
                null
            }
            isMinifyEnabled = false
        }
    }
}

val requireReleaseSigning = tasks.register("requireReleaseSigning") {
    doLast {
        val path = System.getenv("RUMIN_KEYSTORE_FILE")
            ?: throw GradleException("Release signing is required: RUMIN_KEYSTORE_FILE is missing.")
        val keystore = file(path)
        if (!keystore.isFile) {
            throw GradleException("Release signing is required: keystore file does not exist at $path.")
        }
        listOf("RUMIN_KEYSTORE_PASSWORD", "RUMIN_KEY_ALIAS", "RUMIN_KEY_PASSWORD").forEach { key ->
            if (System.getenv(key).isNullOrBlank()) {
                throw GradleException("Release signing is required: $key is missing.")
            }
        }
    }
}

tasks.configureEach {
    if (name in setOf("assembleRelease", "bundleRelease", "packageRelease")) {
        dependsOn(requireReleaseSigning)
    }
}

// Robolectric fetches Android framework jars at test runtime. Prefer the
// Google-hosted Maven Central mirror to avoid shared-runner Central 429 throttling.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    systemProperty(
        "robolectric.dependency.repo.url",
        "https://maven-central.storage-download.googleapis.com/maven2"
    )
    systemProperty("robolectric.dependency.repo.id", "google-central-mirror")
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Official sherpa-onnx Android AAR is downloaded and SHA-256 verified in CI.
    // For a local build, place the official v2.0.3 AAR at app/libs/sherpa-onnx-2.0.3.aar.
    implementation(files("libs/sherpa-onnx-2.0.3.aar"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")
    // Provide a real JVM org.json implementation for AgentVerifier unit tests.
    testImplementation("org.json:json:20240303")
}
