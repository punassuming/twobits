import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library") version "9.5.3"
    id("org.jetbrains.kotlin.android") version "2.4.21"
    id("io.gitlab.arturbosch.detekt") version "1.23.8"
    id("org.jlleitschuh.gradle.ktlint") version "14.2.0"
}

group = "com.twobits.core"

android {
    namespace = "com.twobits.speech"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":local-models"))
    implementation(project(":local-ai"))
    // sherpa-onnx runs the speech models. Its AAR is fetched from GitHub by the settings of each
    // app that uses this module (Scrybe, Ruled) into the repo's .gradle/local-maven, which this
    // build's settings add as a repository.
    implementation("com.k2fsa:sherpa-onnx-android:1.13.0")
    implementation(libs.commons.compress)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)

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

// Same reason detekt is declared here rather than in the root build file: the ktlint plugin also
// inspects the Android extension, and the shared root's classpath has no AGP on it.
//
// The engine version is pinned to match `ktlint` 1.5.0, which is what the pre-commit hook and
// AGENTS.md's local commands use. The Gradle plugin otherwise bundles an older engine, so the tool
// that formats a file and the tool that checks it would disagree — and the disagreement would only
// show up in CI, after the hook had already called the file clean.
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
