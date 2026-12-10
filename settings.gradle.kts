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

// Single-game standalone apps are workspace projects, not Shiori source.
// A local, untracked file may mount them; see README "工作区布局".
val standalone = file("standalone.settings.gradle.kts")
if (standalone.isFile) {
    apply(from = standalone)
}
