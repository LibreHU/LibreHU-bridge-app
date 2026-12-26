import java.io.ByteArrayOutputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

// Version from git: versionName = `git describe` (rolling release tags excluded), versionCode = number of commits.
fun git(vararg args: String): String? =
    try {
        val out = ByteArrayOutputStream()
        val p = ProcessBuilder("git", *args).directory(rootDir).redirectErrorStream(true).start()
        p.inputStream.copyTo(out)
        if (p.waitFor() == 0) out.toString().trim() else null
    } catch (_: Exception) {
        null
    }

// "-<branch>" at the end of versionName: the branch (edition) the APK was built from (GITHUB_REF_NAME in the CI).
fun branchName(): String = System.getenv("GITHUB_REF_NAME")?.takeIf { it.isNotBlank() } ?: git("rev-parse", "--abbrev-ref", "HEAD") ?: "local"

android {
    namespace = "org.librehu.bridge"
    compileSdk = 37

    defaultConfig {
        applicationId = "org.librehu.bridge"
        // Phones: Android 9 and later (the APK Signature Scheme v3 key rotation needs it).
        minSdk = 28
        targetSdk = 35
        versionCode = git("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1
        versionName = (git("describe", "--tags", "--always", "--dirty", "--exclude", "latest-*", "--exclude", "build-*") ?: "dev") + "-" + branchName()
        // Edition (branch) of this build: its rolling release latest-<branch> holds the newer versions (AppUpdate).
        buildConfigField("String", "BRANCH", "\"${branchName()}\"")
    }

    // Size: the 20 languages of the app only; AndroidX and Material bring about 80 more otherwise.
    androidResources {
        localeFilters +=
            listOf(
                "en", "fr", "cs", "es", "hi", "in", "it", "ka", "ko", "nl", "pt-rBR", "pt-rPT", "ro", "ru", "th", "tr",
                "uk", "vi", "zh-rCN", "zh-rTW",
            )
    }

    // Size: no dependency block in the APK (only Google Play reads it).
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // No signing key here: the CI signs the release APK with the LibreHU apps key 2026
    // (tools/ci/sign_apps_key_2026.sh, APK Signature Scheme v3). Debug builds use the Android debug key.

    buildTypes {
        getByName("release") {
            // Optimised by R8 (code and resources shrunk, without renaming: proguard-rules.pro).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        checkReleaseBuilds = false
        // A text missing in one of the 20 languages, or left over in one of them, stops the build.
        error += setOf("MissingTranslation", "ExtraTranslation")
        disable += setOf("OldTargetApi")
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "2g"
            it.maxParallelForks = 3
            it.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    // Android Auto screen (Car App Library, IoT category).
    implementation(libs.car.app)
    // QR code scanner (ZXing, Apache 2.0).
    implementation(libs.zxing.embedded)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.test.core)
    testImplementation(composeBom)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
