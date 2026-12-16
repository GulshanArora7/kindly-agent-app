import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.kindly.assistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.kindly.assistant"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // The speaker model's engine ships native code per processor type; phones are arm64.
        ndk { abiFilters += "arm64-v8a" }
    }

    // The release key never lives in the repository. It is read from keystore.properties
    // (ignored by git) on the maintainer's machine, or from environment variables in the
    // automatic build. Without either, release builds are left unsigned.
    val signing = Properties().apply {
        val file = rootProject.file("keystore.properties")
        if (file.exists()) file.inputStream().use { load(it) }
    }
    fun secret(name: String, variable: String): String? =
        signing.getProperty(name)?.takeIf { it.isNotBlank() } ?: System.getenv(variable)?.takeIf { it.isNotBlank() }
    val releaseStore = secret("storeFile", "KINDLY_KEYSTORE_FILE")

    signingConfigs {
        if (releaseStore != null) {
            create("release") {
                storeFile = file(releaseStore)
                storePassword = secret("storePassword", "KINDLY_KEYSTORE_PASSWORD")
                keyAlias = secret("keyAlias", "KINDLY_KEY_ALIAS")
                keyPassword = secret("keyPassword", "KINDLY_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Not shrunk yet: shrinking needs keep-rules for the model runtime and has to be
            // proven on phones first.
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("roborazzi.test.record", "true")
                // Optional: -PspeakerSamples=<folder with the model and sample recordings> runs the voice check.
                it.systemProperty("kindly.speakerSamples", (project.findProperty("speakerSamples") ?: "").toString())
                it.systemProperty("kindly.whisperFiles", (project.findProperty("whisperFiles") ?: "").toString())
                it.systemProperty("kindly.whisperSize", (project.findProperty("whisperSize") ?: "tiny").toString())
                it.systemProperty("kindly.wakeClips", (project.findProperty("wakeClips") ?: "").toString())
            }
        }
    }
    packaging {
        resources {
            // The Anthropic SDK pulls in Jackson and OkHttp, which ship duplicate licence files.
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/INDEX.LIST",
            )
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    // Screen-lock check before settings that give the assistant more room.
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Official Anthropic SDK (Kotlin uses the Java SDK). Other providers use plain HTTP.
    implementation("com.anthropic:anthropic-java:3.16.0")

    // Runs the on-phone speaker-recognition model ("only respond to my voice").
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.19.2")
    // The same engine for the Mac, so the model can be checked against real recordings in tests.
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.19.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    // Android's org.json is only a stub in local unit tests; this is the real one.
    testImplementation("org.json:json:20240303")

    // Screenshot tests: render the real screens to PNG files on a laptop, no phone needed.
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.32.2")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.32.2")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
