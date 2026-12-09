pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Fossify Phone needs it for IndicatorFastScroll.
        maven("https://www.jitpack.io")
    }
}

rootProject.name = "call-filter"
include(":core", ":screening", ":app", ":detekt-rules", ":phone")
