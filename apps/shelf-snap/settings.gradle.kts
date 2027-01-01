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
        substitute(module("com.twobits.core:web-research")).using(project(":web-research"))
        substitute(module("com.twobits.core:pro")).using(project(":pro"))
        substitute(module("com.twobits.core:agent")).using(project(":agent"))
        substitute(module("com.twobits.core:items")).using(project(":items"))
    }
}

rootProject.name = "shelf-snap"
include(":app")
