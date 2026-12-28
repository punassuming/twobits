import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library") version "9.5.3"
    id("org.jetbrains.kotlin.android") version "2.4.21"
    id("com.google.dagger.hilt.android") version "2.60.1"
    id("com.google.devtools.ksp") version "2.3.13"
    id("io.gitlab.arturbosch.detekt") version "1.23.8"
    id("org.jlleitschuh.gradle.ktlint") version "14.2.0"
}

group = "com.twobits.core"

android {
    namespace = "com.twobits.localai"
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
    implementation("com.twobits.core:local-models")
    implementation("com.twobits.core:debug-log")
    implementation(libs.litertlm.android) {
        // 0.20.1 brings litert-api 2.4.1, which asks for androidx.lifecycle 2.10.0. Lifecycle 2.10
        // lifts every app's Compose to 1.9 at run time only, while the apps still compile against
        // the BOM's 1.7.6, and FlowRow calls then fail with NoSuchMethodError (seen in the Scrybe
        // and Shelf Snap screen tests). litert-api's own classes never touch androidx.lifecycle,
        // so the apps' lifecycle version is kept instead.
        exclude(group = "androidx.lifecycle")
    }
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.work.runtime.ktx)
    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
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
