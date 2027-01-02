import io.gitlab.arturbosch.detekt.extensions.DetektExtension
import org.jlleitschuh.gradle.ktlint.KtlintExtension
import java.net.URI

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.ktlint) apply false
}

val sherpaOnnxVersion = "1.13.0"
val sherpaOnnxGroup = "com.k2fsa"
val sherpaOnnxArtifactId = "sherpa-onnx-android"
val localMavenDir = rootProject.projectDir.resolve(".gradle/local-maven")

tasks.register("downloadSherpaOnnx") {
    group = "dependencies"
    description = "Downloads sherpa-onnx AAR and creates a local Maven repository."

    val sherpaOnnxAarDir = localMavenDir.resolve("${sherpaOnnxGroup.replace('.', '/')}/$sherpaOnnxArtifactId/$sherpaOnnxVersion")
    val sherpaOnnxAar = file(sherpaOnnxAarDir.resolve("$sherpaOnnxArtifactId-$sherpaOnnxVersion.aar"))
    val sherpaOnnxPom = file(sherpaOnnxAarDir.resolve("$sherpaOnnxArtifactId-$sherpaOnnxVersion.pom"))

    outputs.file(sherpaOnnxAar)
    outputs.file(sherpaOnnxPom)

    doLast {
        if (!sherpaOnnxAar.exists()) {
            println("Downloading sherpa-onnx $sherpaOnnxVersion...")
            sherpaOnnxAarDir.mkdirs()
            val downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaOnnxVersion/sherpa-onnx-$sherpaOnnxVersion.aar"
            URI(downloadUrl).toURL().openStream().use { input ->
                sherpaOnnxAar.outputStream().use { output ->
                    input.copyTo(output)
                }
            }

            sherpaOnnxPom.writeText(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>$sherpaOnnxGroup</groupId>
                  <artifactId>$sherpaOnnxArtifactId</artifactId>
                  <version>$sherpaOnnxVersion</version>
                  <packaging>aar</packaging>
                </project>
                """.trimIndent(),
            )
        }
    }
}

// Guards against KSP finishing with no output; see the file for why.
apply(from = "../../gradle/ksp-guard.gradle.kts")

subprojects {
    apply(plugin = "io.gitlab.arturbosch.detekt")
    apply(plugin = "org.jlleitschuh.gradle.ktlint")

    extensions.configure<DetektExtension> {
        // One config for the whole repo, at its root — the three apps each held a
        // byte-identical copy, and shared/ needed a fourth.
        config.setFrom(rootProject.file("../../detekt.yml"))
        basePath = rootProject.projectDir.absolutePath
        parallel = true
    }

    extensions.configure<KtlintExtension> {
        android.set(
            plugins.hasPlugin("com.android.application") ||
                plugins.hasPlugin("com.android.library"),
        )
        outputToConsole.set(true)
        ignoreFailures.set(false)
        filter {
            exclude("**/build/**")
            exclude("**/generated/**")
        }
    }
}

tasks.register("ktlintFormat") {
    description = "Formats Kotlin sources across all Android subprojects."
    group = "formatting"
    dependsOn(subprojects.map { "${it.path}:ktlintFormat" })
    // An included build is not a subproject, so this aggregate would otherwise skip
    // every shared module — same reason `sharedUnitTest` and `detekt` bridge across.
    dependsOn(gradle.includedBuild("shared").task(":ktlintFormat"))
}

tasks.register("ktlintCheck") {
    description = "Runs ktlint checks across all Android subprojects."
    group = "verification"
    dependsOn(subprojects.map { "${it.path}:ktlintCheck" })
    // An included build is not a subproject, so this aggregate would otherwise skip
    // every shared module — same reason `sharedUnitTest` and `detekt` bridge across.
    dependsOn(gradle.includedBuild("shared").task(":ktlintCheck"))
}

tasks.register("detekt") {
    description = "Runs detekt across all Android subprojects."
    group = "verification"
    dependsOn(subprojects.map { "${it.path}:detekt" })
    // Same reason as `sharedUnitTest`: an included build is not a subproject, so this
    // aggregate would otherwise skip every shared module.
    dependsOn(gradle.includedBuild("shared").task(":detekt"))
}

tasks.register("sharedUnitTest") {
    description = "Runs unit tests in the composite `shared` build, which app-side test tasks never reach."
    group = "verification"
    // An included build only runs the tasks needed to produce the artifacts it substitutes, so
    // `testDebugUnitTest` here never descends into `shared`. Without this, a test added under
    // shared/ passes locally and gates nothing in CI.
    dependsOn(gradle.includedBuild("shared").task(":local-models:test"))
    dependsOn(gradle.includedBuild("shared").task(":debug-log:testDebugUnitTest"))
    dependsOn(gradle.includedBuild("shared").task(":network:testDebugUnitTest"))
    dependsOn(gradle.includedBuild("shared").task(":secure-store:testDebugUnitTest"))
    dependsOn(gradle.includedBuild("shared").task(":speech:testDebugUnitTest"))
    dependsOn(gradle.includedBuild("shared").task(":local-ai:testDebugUnitTest"))
    dependsOn(gradle.includedBuild("shared").task(":pro:test"))
}
