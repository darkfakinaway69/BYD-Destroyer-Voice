import java.time.Duration
import org.gradle.api.tasks.testing.logging.TestExceptionFormat

import java.util.Properties
import javax.inject.Inject
import org.gradle.process.ExecOperations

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

/**
 * Builds the core (folder rust/) with cargo: for Android with the NDK's compiler, or ("host") for this computer, for the
 * tests. Needs Rust; if it isn't there the message says what to run.
 */
abstract class BuildCore @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    @get:Input abstract val abis: ListProperty<String>
    @get:Input abstract val minSdk: Property<Int>
    @get:Internal abstract val ndk: DirectoryProperty
    @get:Internal abstract val crate: DirectoryProperty
    @get:Internal abstract val work: DirectoryProperty
    @get:OutputDirectory abstract val out: DirectoryProperty

    @TaskAction fun build() {
        val windows = System.getProperty("os.name").startsWith("Windows")
        val home = System.getProperty("user.home")
        val cargoHome = System.getenv("CARGO_HOME") ?: "$home/.cargo"
        val exe = if (windows) ".exe" else ""
        val cargo = File(cargoHome, "bin/cargo$exe").takeIf { it.exists() }?.path ?: "cargo"
        // Windows: Rust's own GNU tools, so Visual Studio isn't needed.
        val toolchain = if (windows) "stable-x86_64-pc-windows-gnu" else "stable"
        out.get().asFile.apply { deleteRecursively(); mkdirs() }
        for (abi in abis.get()) {
            val (target, clang) = when (abi) {
                "arm64-v8a" -> "aarch64-linux-android" to "aarch64-linux-android"
                "armeabi-v7a" -> "armv7-linux-androideabi" to "armv7a-linux-androideabi"
                "x86_64" -> "x86_64-linux-android" to "x86_64-linux-android"
                else -> "" to ""
            }
            // Folder names of this computer (with its user's name) must not end up in the published app.
            val flags = mutableListOf("--remap-path-prefix=${File(cargoHome).path}=cargo", "--remap-path-prefix=${File(home).path}=home", "--remap-path-prefix=${crate.get().asFile.path}=core")
            val env = mutableMapOf("CARGO_TARGET_DIR" to work.get().asFile.path)
            if (target.isNotEmpty()) {
                val bin = ndk.get().dir("toolchains/llvm/prebuilt").asFile.listFiles()!!.first().resolve("bin")
                env["CARGO_TARGET_${target.uppercase().replace('-', '_')}_LINKER"] = bin.resolve("clang$exe").path
                flags += listOf("-Clink-arg=--target=$clang${minSdk.get()}", "-Clink-arg=-Wl,-z,max-page-size=16384")
            }
            env["CARGO_ENCODED_RUSTFLAGS"] = flags.joinToString("\u001f")
            val command = listOf(cargo, "+$toolchain", "build", "--release", "--locked", "--quiet") + if (target.isEmpty()) emptyList() else listOf("--target", target)
            val r = exec.exec { workingDir = crate.get().asFile; environment(env); commandLine(command); isIgnoreExitValue = true }
            if (r.exitValue != 0) throw GradleException("The Rust core wasn't built (see above). If Rust or this target is missing: install it from https://rustup.rs, then run:\n" +
                "rustup toolchain install $toolchain --profile minimal --target aarch64-linux-android --target armv7-linux-androideabi --target x86_64-linux-android")
            val built = work.get().asFile.resolve(if (target.isEmpty()) "release" else "$target/release")
            built.listFiles()!!.filter { it.name.contains("voice_core") && it.extension in listOf("so", "dll", "dylib") }
                .forEach { it.copyTo(out.get().asFile.resolve(if (target.isEmpty()) it.name else "$abi/${it.name}"), overwrite = true) }
        }
    }
}
fun BuildCore.setUp(vararg forAbis: String) {
    crate.set(rootProject.layout.projectDirectory.dir("rust"))
    sources.from(rootProject.fileTree("rust") { include("src/**", "Cargo.toml", "Cargo.lock") })
    work.set(layout.buildDirectory.dir("rust"))
    minSdk.set(29)
    abis.set(forAbis.toList())
}
val hostCore = tasks.register<BuildCore>("buildCoreHost") { setUp("host"); out.set(layout.buildDirectory.dir("core-host")) }
androidComponents.onVariants { v ->
    val name = v.name.replaceFirstChar { it.uppercase() }
    val task = tasks.register<BuildCore>("buildCore$name") {
        if (v.buildType == "release") setUp("arm64-v8a", "armeabi-v7a") else setUp("arm64-v8a", "x86_64")      // x86_64: the emulator
        ndk.set(androidComponents.sdkComponents.ndkDirectory)
    }
    v.sources.jniLibs?.addGeneratedSourceDirectory(task, BuildCore::out)
}

android {
    namespace = "com.gil.byd.destroyer.voice"
    compileSdk = 37          // Material 3 1.5.0 needs it to build; the app still runs on Android 10
    ndkVersion = "27.0.12077973"      // its compiler links the Rust core

    defaultConfig {
        applicationId = "com.gil.byd.destroyer.voice"
        minSdk = 29          // Android 10
        // 29 on purpose: "Voices on this device" reads Download and USB sticks without a file picker (many head units have none).
        targetSdk = 29
        versionName = "0.0.2"
        versionCode = versionCodeOf(versionName!!)      // never by hand
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
    packaging { jniLibs { useLegacyPackaging = true; excludes += "**/libonnxruntime4j_jni.so" } }      // its Java part isn't used: the core calls ONNX Runtime itself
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
                it.dependsOn(hostCore)
                it.systemProperty("core.dir", layout.buildDirectory.dir("core-host").get().asFile.absolutePath)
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
    // Runs the voices, called by the Rust core. No Google services needed.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    debugImplementation("androidx.compose.ui:ui-tooling:$compose")
    implementation("androidx.compose.ui:ui-tooling-preview:$compose")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.32.0")   // the same version for computers: SpeakingTest runs the real voice
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("junit:junit:4.13.2")
}
