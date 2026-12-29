import java.time.Duration
import org.gradle.api.tasks.testing.logging.TestExceptionFormat

import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Optional signing: keystore.properties next to this file (storeFile, storePassword, keyAlias, keyPassword).
val signProps = Properties().apply {
    val f = file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

/**
 * The version code, made from the version name (as in the other BYD Destroyer apps): 1.8.1.dev-1 = 10801001, 1.8.1 = 10801999.
 */
fun versionCodeOf(name: String): Int {
    val m = Regex("""(\d{1,2})\.(\d{1,2})(?:\.(\d{1,2}))?(?:\.dev-(\d{1,3})|-beta(\d{0,3}))?""").matchEntire(name)
        ?: throw GradleException("\"$name\" isn't a version name like 1.8.1 or 1.8.1.dev-1 (each number at most 99)")
    val (major, minor, patch, dev, beta) = m.destructured
    val isTest = name.contains("dev") || name.contains("beta")
    val last = if (isTest) (dev + beta).toIntOrNull() ?: 0 else 999      // a regular version comes after its test versions
    if (isTest && last > 998) throw GradleException("\"$name\": at most 998 test versions")
    return major.toInt() * 10_000_000 + minor.toInt() * 100_000 + (patch.toIntOrNull() ?: 0) * 1_000 + last
}

android {
    namespace = "com.gil.byd.destroyer.voice"
    compileSdk = 37          // Material 3 1.5.0 needs it to build; the app still runs on Android 10

    defaultConfig {
        applicationId = "com.gil.byd.destroyer.voice"
        minSdk = 29          // Android 10
        // 29 on purpose: "Voices on this device" reads Download and USB sticks without a file picker (many head units have none).
        targetSdk = 29
        versionName = "0.0.1"
        versionCode = versionCodeOf(versionName!!)      // never by hand
    }

    signingConfigs {
        if (signProps.containsKey("storeFile")) {
            create("release") {
                storeFile = file(signProps.getProperty("storeFile"))
                storePassword = signProps.getProperty("storePassword")
                keyAlias = signProps.getProperty("keyAlias")
                keyPassword = signProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug { ndk { abiFilters += listOf("arm64-v8a", "x86_64") } }
        release {
            // Head units and phones are ARM; debug builds have x86_64 too, for the emulator.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // ONNX Runtime is big: compressed in the APK, the download is much smaller.
    packaging { jniLibs { useLegacyPackaging = true } }
    androidResources { noCompress += listOf("zip", "onnx") }
    // Only for drawing preview pictures of the screen on a computer (./gradlew testDebugUnitTest)
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "2g"
                it.timeout.set(Duration.ofMinutes(12))     // a test that never ends fails the build
                it.testLogging { events("started", "failed"); exceptionFormat = TestExceptionFormat.FULL }
                it.setForkEvery(1)      // each test class starts fresh: Compose stops updating in later ones otherwise
                it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2/")
                it.environment("ORT_DISABLE_TELEMETRY", "1")
                it.systemProperty("shot.dir", rootProject.file("screenshots").path)
            }
        }
    }
    lint { disable += listOf("ExpiredTargetSdkVersion", "OldTargetApi") }
}

dependencies {
    // Material 3 1.5.0 with the Compose version it was released with (1.12).
    val compose = "1.12.0"
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.compose.ui:ui:$compose")
    implementation("androidx.compose.foundation:foundation:$compose")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.graphics:graphics-shapes:1.0.1")
    // Runs the voices. No Google services needed.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    debugImplementation("androidx.compose.ui:ui-tooling:$compose")
    implementation("androidx.compose.ui:ui-tooling-preview:$compose")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
