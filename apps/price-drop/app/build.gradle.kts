import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

// Robolectric downloads Android's runtime jar from Maven Central the first time a test runs, outside
// Gradle, so one network blip failed ProWorkerE2eTest in CI (PR #243). Gradle fetches the jar instead,
// with its own retries and cache, and Robolectric runs offline from that copy.
val robolectricRuntime by configurations.creating { isTransitive = false }
val robolectricDepsDir = layout.buildDirectory.dir("robolectric-deps")
val copyRobolectricRuntime by tasks.registering(Copy::class) {
    from(robolectricRuntime)
    into(robolectricDepsDir)
}

android {
    namespace = "com.twobits.pricedrop"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.twobits.pricedrop"
        minSdk = 26
        targetSdk = 35
        versionCode = 28001
        versionName = "0.28.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release signing is driven by environment variables so CI can inject a keystore
    // via secrets. When they are absent (local dev, forked PRs) we fall back to the
    // debug signing config so `assembleRelease` still produces an installable APK.
    // Use ?: "" so releaseStoreFile is non-nullable (file() takes Any, not Any?).
    val releaseStoreFile = System.getenv("SIGNING_STORE_FILE") ?: ""
    val hasReleaseSigning = releaseStoreFile.isNotBlank() && file(releaseStoreFile).exists()

    val releaseStorePassword = System.getenv("SIGNING_STORE_PASSWORD") ?: ""
    val releaseKeyAlias = System.getenv("SIGNING_KEY_ALIAS") ?: ""
    val releaseKeyPassword = System.getenv("SIGNING_KEY_PASSWORD") ?: ""

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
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
                    // Debug-signed so the artifact is still installable for testing.
                    signingConfigs.getByName("debug")
                }
        }
    }

    bundle {
        language { enableSplit = true }
        density { enableSplit = true }
        abi { enableSplit = true }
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
    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets.getByName("main").assets.srcDir(
        layout.buildDirectory.dir("generated/assets/changelog"),
    )
    sourceSets.getByName("test").resources.srcDir(
        rootProject.file("../../shared/contracts/price-drop/v2/fixtures"),
    )

    lint {
        abortOnError = false
        checkReleaseBuilds = false
        warningsAsErrors = false
    }

    // JVM screen tests run the real app under Robolectric (no emulator needed).
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                it.dependsOn(copyRobolectricRuntime)
                it.systemProperty("robolectric.offline", "true")
                it.systemProperty("robolectric.dependency.dir", robolectricDepsDir.get().asFile.path)
                it.systemProperty(
                    "twobits.screenshotDir",
                    layout.buildDirectory
                        .dir("outputs/screenshots")
                        .get()
                        .asFile.path,
                )
                // Opt-in Pro end-to-end tests against a local fake-upstream Worker
                // (twobits-worker: npm run dev:fake). Skipped when unset.
                System.getenv("TWOBITS_WORKER_URL")?.let { url -> it.systemProperty("twobits.workerUrl", url) }
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        // Material3's TopAppBar (and related components) are gated behind
        // @ExperimentalMaterial3Api, which is @RequiresOptIn(level = ERROR). They're
        // used across many screens, so opt in once here rather than annotating each
        // file. Without this the debug Kotlin compile fails with "This material API
        // is experimental…" errors.
        freeCompilerArgs.add("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api")
    }
}

// Bundle apps/pricedrop/CHANGELOG.md into the app's assets so the in-app "What's new"
// screen renders the same source of truth that CI maintains.
val generatedChangelogAssetsDir = layout.buildDirectory.dir("generated/assets/changelog")

val copyChangelogToAssets by tasks.registering(Copy::class) {
    val changelog = projectDir.resolve("../CHANGELOG.md")
    from(changelog)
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

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // CameraX
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)

    // DataStore
    implementation(libs.datastore.preferences)

    // Networking
    implementation(libs.okhttp)
    implementation(libs.gson)
    implementation(libs.kotlinx.serialization.json)

    // Permissions
    implementation(libs.accompanist.permissions)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // WorkManager
    implementation(libs.work.runtime.ktx)
    implementation(libs.hilt.work)

    // ML Kit barcode scanning
    implementation(libs.mlkit.barcode.scanning)

    // Vico price chart
    implementation(libs.vico.compose.m3)

    // Shared core modules
    implementation("com.twobits.core:billing")
    implementation("com.twobits.core:common")
    implementation("com.twobits.core:api-keys")
    implementation("com.twobits.core:network")
    implementation("com.twobits.core:design")
    implementation("com.twobits.core:secure-store")
    implementation("com.twobits.core:local-models")
    implementation("com.twobits.core:local-ai")
    implementation("com.twobits.core:debug-log")
    implementation("com.twobits.core:debug-log-ui")
    implementation("com.twobits.core:web-research")
    implementation("com.twobits.core:agent")
    implementation("com.twobits.core:pro")

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    robolectricRuntime(libs.robolectric.android.all)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.androidx.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    testImplementation(libs.hilt.android.testing)
    testImplementation(libs.mockk)
    kspTest(libs.hilt.compiler)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.0")
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
