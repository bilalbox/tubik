pluginManagement {
    includeBuild("build-logic/quality")
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        maven("https://jitpack.io")
    }
}

rootProject.name = "Tubik"

include(":app")

include(":baselineprofile")

include(":core-model")

include(":core-data")

include(":core-youtube-proto")

include(":core-youtube")

include(":core-domain")

include(":core-player")

include(":core-downloads")

include(":shared-ui")

include(":desktopApp")
