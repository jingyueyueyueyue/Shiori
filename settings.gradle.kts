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
    }
}

rootProject.name = "Shiori"
include(":launcher")
include(":engine-performance")
include(":engine-majiro")
include(":engine-cs2")
include(":narcissu")
include(":rurinokasane")
