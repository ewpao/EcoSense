pluginManagement {
    repositories {
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            // CI has intermittently failed to reach Central for the pinned KSP plugin.
            maven("https://maven-central.storage-download.googleapis.com/maven2") {
                name = "GoogleHostedCentralForKsp"
                content { includeGroup("com.google.devtools.ksp") }
            }
        }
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
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            // Large Robolectric test artifacts can hit rate limits on the shared CI runner IP.
            maven("https://maven-central.storage-download.googleapis.com/maven2") {
                name = "GoogleHostedCentralForRobolectric"
                content { includeGroup("org.robolectric") }
            }
        }
        mavenCentral()
    }
}

rootProject.name = "EcoSense"
include(":app")
