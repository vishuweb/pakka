plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// A19: the release key comes from ~/.gradle/gradle.properties, never the repo: pakka.keystore (the file's path),
// pakka.keystore.password, pakka.key.alias and pakka.key.password. Without all four, the release and eval builds are
// signed with the debug key (so a clean clone still builds), and the build says so.
val releaseKey = listOf("pakka.keystore", "pakka.keystore.password", "pakka.key.alias", "pakka.key.password")
    .associateWith { providers.gradleProperty(it).orNull }

/**
 * A1: a Gradle property as a Java string literal for BuildConfig, empty when it isn't set. The alert server's address
 * and the Telegram bot's name come only from ~/.gradle/gradle.properties (pakka.relay.url, pakka.relay.bot), never
 * from the repo; a clean clone builds with both empty, and the address can then be set under Developer.
 */
fun quotedProp(p: String): String {
    val v = providers.gradleProperty(p).orNull.orEmpty().trim()
    require('"' !in v && '\\' !in v) { "$p: no quotes or backslashes" }
    return "\"$v\""
}

android {
    namespace = "app.pakka"
    // Compose 1.13.1 needs API 37.1 or later (plan said 37).
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "app.pakka"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += "arm64-v8a" }
        // A1: the hosted alert server and its bot, prefilled so alerts need only Register (D-34). The eval build inherits them.
        buildConfigField("String", "RELAY_URL", quotedProp("pakka.relay.url"))
        buildConfigField("String", "RELAY_BOT", quotedProp("pakka.relay.bot"))
    }

    // O1: BuildConfig.BUILD_TYPE hides the Developer screen in release builds until it is unlocked; VERSION_NAME is
    // shown in Settings.
    buildFeatures { buildConfig = true }

    signingConfigs {
        if (releaseKey.values.all { !it.isNullOrBlank() }) {
            create("release") {
                storeFile = file(releaseKey.getValue("pakka.keystore")!!)
                storePassword = releaseKey.getValue("pakka.keystore.password")
                keyAlias = releaseKey.getValue("pakka.key.alias")
                keyPassword = releaseKey.getValue("pakka.key.password")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug").also {
                logger.warn("pakka: no release key in ~/.gradle/gradle.properties, so the release build is signed with the debug key")
            }
        }
        // A18: the eval build, the release build plus the consented test-set capture (src/eval). It installs next to
        // the release app; the release and debug builds have no capture code at all (src/release, src/debug).
        create("eval") {
            initWith(getByName("release"))
            applicationIdSuffix = ".eval"
            versionNameSuffix = "-eval"
            matchingFallbacks += listOf("release")
        }
    }
    // Eval-only code (the test-set writer, the A18 runners) is compiled into the eval APK and into the unit tests, never
    // into the debug or release APK.
    sourceSets {
        getByName("eval").kotlin.srcDir("src/evalShared/kotlin")
        getByName("test").kotlin.srcDir("src/evalShared/kotlin")
    }

    // android.util.Log and friends return defaults in JVM unit tests instead of throwing.
    testOptions.unitTests.isReturnDefaultValues = true

    packaging {
        // sherpa-onnx's JNI library needs only libonnxruntime; its C and C++ API libraries are for native callers.
        jniLibs.excludes += setOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.zxing.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.litertlm.android) {
        // Play's model delivery (LiteRT's AiPackModelProvider) is unused; it would bring Google Play services and
        // androidx.fragment 1.1.0 into the app. The model comes from adb push, the file picker or the download.
        exclude(group = "com.google.android.play", module = "ai-delivery")
    }
    implementation(libs.coroutines.core)
    // Vosk without its transitive JNA jar: the JNA AAR carries the native libraries.
    implementation(libs.vosk.android) { artifact { type = "aar" } }
    implementation(libs.jna) { artifact { type = "aar" } }
    // From the GitHub release (not on Maven), fetched by scripts/fetch_models.py.
    implementation(files("libs/sherpa-onnx-2.0.4.aar"))
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.kotlin.test.junit5)
    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.coroutines.test)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
