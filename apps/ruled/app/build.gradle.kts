import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

// Robolectric's Android runtime jar comes through Gradle, as in PriceDrop (PR #243), so tests run
// offline from Gradle's cache.
val robolectricRuntime by configurations.creating { isTransitive = false }
val robolectricDepsDir = layout.buildDirectory.dir("robolectric-deps")
val copyRobolectricRuntime by tasks.registering(Copy::class) {
    from(robolectricRuntime)
    into(robolectricDepsDir)
}

android {
    namespace = "com.twobits.ruled"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.twobits.ruled"
        minSdk = 26
        targetSdk = 35
        versionCode = 2000
        versionName = "0.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release signing comes from environment variables so CI can inject a keystore; without them
    // the release build is debug-signed so it still installs.
    val releaseStoreFile = System.getenv("SIGNING_STORE_FILE") ?: ""
    val hasReleaseSigning = releaseStoreFile.isNotBlank() && file(releaseStoreFile).exists()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD") ?: ""
                keyAlias = System.getenv("SIGNING_KEY_ALIAS") ?: ""
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig =
                if (hasReleaseSigning) {
                    signingConfigs.getByName("release")
                } else {
                    signingConfigs.getByName("debug")
                }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Phone files: a release APK is built once per chip type instead of one file carrying all of
    // them, so a phone downloads only its own native libraries (the on-phone AI and speech engines
    // are most of the app's size). The release publishes the arm64-v8a file as the app's APK and
    // the others beside it. The App Bundle already splits by chip type for Play. Debug builds stay
    // one file for every chip type, and a bundle build turns this off (AGP 9 can't shrink both).
    splits {
        abi {
            isEnable =
                gradle.startParameter.taskNames.none { it.contains("bundle", ignoreCase = true) } &&
                gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }
    bundle {
        abi { enableSplit = true }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets.getByName("main").assets.srcDir(
        layout.buildDirectory.dir("generated/assets/changelog"),
    )

    lint {
        abortOnError = false
        checkReleaseBuilds = false
        warningsAsErrors = false
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // Screen captures (see src/test/.../ScreensTest.kt) render real pixels.
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                it.systemProperty(
                    "twobits.screenshotDir",
                    layout.buildDirectory
                        .dir("outputs/screenshots")
                        .get()
                        .asFile.path,
                )
                it.dependsOn(copyRobolectricRuntime)
                it.systemProperty("robolectric.offline", "true")
                it.systemProperty("robolectric.dependency.dir", robolectricDepsDir.get().asFile.path)
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api")
    }
}

// The app's CHANGELOG.md goes into its assets for the What's new screen.
val generatedChangelogAssetsDir = layout.buildDirectory.dir("generated/assets/changelog")

val copyChangelogToAssets by tasks.registering(Copy::class) {
    from(projectDir.resolve("../CHANGELOG.md"))
    into(generatedChangelogAssetsDir)
    rename { "CHANGELOG.md" }
}

tasks.named("preBuild") {
    dependsOn(copyChangelogToAssets)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.datastore.preferences)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)

    implementation("com.twobits.core:common")
    implementation("com.twobits.core:network")
    implementation("com.twobits.core:design")
    implementation("com.twobits.core:secure-store")
    implementation("com.twobits.core:items")
    implementation("com.twobits.core:speech")
    implementation("com.twobits.core:app-kit")
    implementation("com.twobits.core:billing")
    implementation("com.twobits.core:pro")
    implementation("com.twobits.core:local-models")
    implementation("com.twobits.core:local-ai")
    implementation("com.twobits.core:debug-log")
    implementation("com.twobits.core:debug-log-ui")
    implementation("com.twobits.core:web-research")
    implementation("com.twobits.core:agent")

    // On-device model downloads run as WorkManager jobs.
    implementation(libs.work.runtime.ktx)

    // The camera preview the kit's scanner needs (Ruled reads no barcodes itself).
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    robolectricRuntime(libs.robolectric.android.all)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.androidx.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    testImplementation(libs.mockk)
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
