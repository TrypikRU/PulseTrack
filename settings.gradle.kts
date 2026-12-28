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
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

// Gradle 9.9 still marks centralized repository enforcement as incubating.
@Suppress("UnstableApiUsage")
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "PulseTrack"
include(":benchmark")
include(":core:sync")
include(":core:health")
include(":core:watch", ":wear:app")
include(":app", ":core:designsystem", ":feature:home", ":core:workout", ":core:charts", ":feature:workout")
