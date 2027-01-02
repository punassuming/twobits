import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/**
 * The app kit: the plumbing every TwoBits app has, in one place for the newer apps (Hoardr,
 * Given, Ruled). An app describes itself with an AppProfile (its id, Pro plan and AI jobs) and
 * gets: each AI job routed to Pro (the TwoBits worker), the person's own key or the on-device
 * model; the on-device model download; billing and the Pro screen; AI settings; What's New;
 * the debug log and crash warning; theme choice; onboarding.
 *
 * Uses Hilt for its view models and singletons. The app provides AppProfile and a
 * DataStore<Preferences>, OkHttpClient and CloudTextClient, as it already does.
 */
plugins {
    id("com.android.library") version "9.5.3"
    id("org.jetbrains.kotlin.android") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21"
    id("com.google.dagger.hilt.android") version "2.60.1"
    id("com.google.devtools.ksp") version "2.3.13"
    id("io.gitlab.arturbosch.detekt") version "1.23.8"
    id("org.jlleitschuh.gradle.ktlint") version "14.2.0"
}

group = "com.twobits.core"

android {
    namespace = "com.twobits.appkit"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":items"))
    api(project(":network"))
    api(project(":billing"))
    api(project(":pro"))
    api(project(":design"))
    api(project(":debug-log"))
    api(project(":debug-log-ui"))
    api(project(":local-models"))
    api(project(":local-ai"))
    api(project(":common"))
    api(project(":secure-store"))
    api(project(":web-research"))
    api(project(":agent"))
    implementation(libs.okhttp)
    api(libs.mlkit.barcode.scanning)
    api(libs.camerax.core)
    api(libs.camerax.camera2)
    api(libs.camerax.lifecycle)
    api(libs.camerax.view)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.datastore.preferences)
    implementation(platform(libs.androidx.compose.bom))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

// Applied per module, not from the root build file: see the comment there on why
// `subprojects { apply(...) }` cannot work in this build.
detekt {
    config.setFrom(rootProject.file("../detekt.yml"))
    basePath = rootProject.projectDir.absolutePath
    parallel = true
}

// See debug-log-ui/build.gradle.kts for why ktlint is pinned and configured per module.
ktlint {
    version.set("1.5.0")
    android.set(true)
    outputToConsole.set(true)
    ignoreFailures.set(false)
    filter {
        exclude("**/build/**")
        exclude("**/generated/**")
    }
}
