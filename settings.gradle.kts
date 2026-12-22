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
include(":engine-entisgls")

// Single-game standalone apps are workspace projects, not Shiori source.
// Local builds can opt into additional Gradle modules.
val standalone = file("standalone.settings.gradle.kts")
if (standalone.isFile) {
    apply(from = standalone)
}
