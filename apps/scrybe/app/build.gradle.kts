import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

val releaseKeystorePath: String? = System.getenv("KEYSTORE_PATH")
val repositoryChangelog = projectDir.resolve("../CHANGELOG.md")
val generatedChangelogAssetsDir = layout.buildDirectory.dir("generated/assets/changelog")
val bundleChangelogAsset =
    tasks.register<Copy>("bundleChangelogAsset") {
        from(repositoryChangelog)
        into(generatedChangelogAssetsDir)
        rename { "CHANGELOG.md" }
    }

if (releaseKeystorePath != null) {
    listOf("STORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD").forEach { varName ->
        requireNotNull(System.getenv(varName)) {
            "KEYSTORE_PATH is set but $varName is missing. " +
                "All four signing variables (KEYSTORE_PATH, STORE_PASSWORD, " +
                "KEY_ALIAS, KEY_PASSWORD) must be provided together."
        }
    }
}

android {
    namespace = "dev.scrybe.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.scrybe.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 1059000
        versionName = "1.59.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("release") {
            storeFile = releaseKeystorePath?.let { file(it) }
            storePassword = System.getenv("STORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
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
                if (releaseKeystorePath != null) {
                    signingConfigs.getByName("release")
                } else {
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
    buildFeatures {
        compose = true
        buildConfig = true
    }
    splits {
        abi {
            // AGP 9 fails buildReleasePreBundle ("Multiple shrunk-resources files found") when
            // split APKs and an App Bundle are shrunk in the same build — the bundle already
            // carries every ABI (see the `bundle { abi { enableSplit = true } }` block above),
            // so splits only make sense when no bundle task is also being built this invocation.
            isEnable = gradle.startParameter.taskNames.none { it.contains("bundle", ignoreCase = true) }
            reset()
            // Added x86_64 for emulator support
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs.useLegacyPackaging = false
    }
    sourceSets.getByName("main").assets.srcDir(generatedChangelogAssetsDir)

    // JVM screen tests run the real app under Robolectric (no emulator needed).
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                // Print the whole stack trace of a failing test in the build log, so a CI-only
                // failure can be read without downloading the test-results artifact.
                it.testLogging {
                    events("failed")
                    exceptionFormat = TestExceptionFormat.FULL
                }
                it.systemProperty(
                    "twobits.screenshotDir",
                    layout.buildDirectory
                        .dir("outputs/screenshots")
                        .get()
                        .asFile.path,
                )
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

tasks.named("preBuild").configure {
    dependsOn(bundleChangelogAsset)
}

dependencies {
    implementation("com.twobits.core:billing")
    implementation("com.twobits.core:debug-log")
    implementation("com.twobits.core:debug-log-ui")
    implementation("com.twobits.core:common")
    implementation("com.twobits.core:secure-store")
    implementation("com.twobits.core:design")

    implementation(project(":core:audio"))
    implementation(project(":core:local-ai"))
    implementation(project(":core:base")) // Renamed from :core:common
    implementation(project(":core:database"))
    implementation(project(":core:datastore"))
    implementation(project(":core:model"))
    implementation(project(":core:transforms"))
    implementation(project(":core:transcription"))
    implementation(project(":core:backup"))

    implementation(project(":feature:ask"))
    implementation(project(":feature:capture"))
    implementation(project(":feature:file-manager"))
    implementation(project(":feature:profiles"))
    implementation(project(":feature:session-detail"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:tasks"))
    implementation(project(":service:recording"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    // Referenced directly (not just transitively via core:local-ai) so lint's MissingClass
    // check can resolve androidx.work.impl.foreground.SystemForegroundService, which this
    // module's own manifest declares a foregroundServiceType override for (see runLlmDownload).
    implementation(libs.work.runtime.ktx)
    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)
    implementation(libs.hilt.navigation.compose)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.androidx.junit.ext)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.hilt.android.testing)
    testImplementation(libs.mockk)
    testImplementation(libs.androidx.room.ktx)
    kspTest(libs.hilt.android.compiler)
    androidTestImplementation(libs.androidx.junit.ext)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.room.ktx)
    androidTestImplementation(libs.androidx.room.runtime)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.0")
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
