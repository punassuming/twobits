pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

// ─── Sherpa-ONNX bootstrap ────────────────────────────────────────────────────
// Dependency resolution runs during Gradle configuration (after settings but
// before any task executes), so a downloadSherpaOnnx task always fires too late.
// Pre-download the AAR here, in the initialization phase, so it exists in the
// local-maven directory before Gradle attempts to resolve any configuration.
val sherpaBootstrapVersion = "1.13.0"
val sherpaBootstrapGroup = "com.k2fsa"
val sherpaBootstrapArtifact = "sherpa-onnx-android"
// At the repo root, so the shared build (its :speech module) resolves the same AAR.
val localMavenDir = settingsDir.resolve("../../.gradle/local-maven")
val sherpaAarDir =
    localMavenDir.resolve(
        "${sherpaBootstrapGroup.replace('.', '/')}/$sherpaBootstrapArtifact/$sherpaBootstrapVersion",
    )
val sherpaAarFile = sherpaAarDir.resolve("$sherpaBootstrapArtifact-$sherpaBootstrapVersion.aar")
val sherpaPomFile = sherpaAarDir.resolve("$sherpaBootstrapArtifact-$sherpaBootstrapVersion.pom")

if (!sherpaAarFile.exists()) {
    logger.lifecycle("Downloading sherpa-onnx $sherpaBootstrapVersion...")
    sherpaAarDir.mkdirs()
    val downloadUrl =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaBootstrapVersion" +
            "/sherpa-onnx-$sherpaBootstrapVersion.aar"
    java.net.URI(downloadUrl).toURL().openStream().use { input ->
        // Written to a temporary name and renamed once complete, so a cut-off download is never taken
        // for the library on the next build.
        val partFile = sherpaAarDir.resolve("$sherpaBootstrapArtifact-$sherpaBootstrapVersion.aar.part")
        partFile.outputStream().use { output -> input.copyTo(output) }
        check(partFile.renameTo(sherpaAarFile)) { "Couldn't move the downloaded sherpa-onnx AAR into place" }
    }
    sherpaPomFile.writeText(
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <project>
          <modelVersion>4.0.0</modelVersion>
          <groupId>$sherpaBootstrapGroup</groupId>
          <artifactId>$sherpaBootstrapArtifact</artifactId>
          <version>$sherpaBootstrapVersion</version>
          <packaging>aar</packaging>
        </project>
        """.trimIndent(),
    )
    logger.lifecycle("sherpa-onnx $sherpaBootstrapVersion downloaded.")
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = localMavenDir.toPath().toUri() }
    }
    versionCatalogs {
        create("libs") {
            from(files("../../gradle/libs.versions.toml"))
        }
    }
}

includeBuild("../../shared") {
    dependencySubstitution {
        substitute(module("com.twobits.core:billing")).using(project(":billing"))
        substitute(module("com.twobits.core:common")).using(project(":common"))
        substitute(module("com.twobits.core:api-keys")).using(project(":api-keys"))
        substitute(module("com.twobits.core:network")).using(project(":network"))
        substitute(module("com.twobits.core:design")).using(project(":design"))
        substitute(module("com.twobits.core:secure-store")).using(project(":secure-store"))
        substitute(module("com.twobits.core:local-models")).using(project(":local-models"))
        substitute(module("com.twobits.core:local-ai")).using(project(":local-ai"))
        substitute(module("com.twobits.core:debug-log")).using(project(":debug-log"))
        substitute(module("com.twobits.core:debug-log-ui")).using(project(":debug-log-ui"))
        substitute(module("com.twobits.core:pro")).using(project(":pro"))
        substitute(module("com.twobits.core:agent")).using(project(":agent"))
        substitute(module("com.twobits.core:speech")).using(project(":speech"))
    }
}

rootProject.name = "scrybe-android"

include(":app")

// Core modules
include(":core:ask")
include(":core:local-ai")
include(":core:base") // Renamed from :core:common to avoid confusion with shared :common
project(":core:base").projectDir = File(settingsDir, "core/common")

include(":core:model")
include(":core:database")
include(":core:datastore")
include(":core:audio")
include(":core:transcription")
include(":core:transforms")
include(":core:export")
include(":core:backup")

// Feature modules
include(":feature:ask")
include(":feature:capture")
include(":feature:file-manager")
include(":feature:profiles")
include(":feature:session-detail")
include(":feature:settings")
include(":feature:tasks")

// Service modules
include(":service:recording")

// Workers
include(":workers")
