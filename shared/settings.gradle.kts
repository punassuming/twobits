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

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // sherpa-onnx for :speech, fetched by the settings of the apps that use it (Scrybe, Ruled).
        maven { url = settingsDir.resolve("../.gradle/local-maven").toPath().toUri() }
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "twobits-core"

include(":billing")
include(":common")
include(":api-keys")
include(":network")
include(":design")
include(":secure-store")
include(":local-models")
include(":local-ai")
include(":debug-log")
include(":debug-log-ui")
include(":pro")
include(":agent")
include(":web-research")
include(":items")
include(":app-kit")
include(":speech")
