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

rootProject.name = "strict-lock"

// core: timer, restart, storage and blocking rules, with no Android code.
// app: the app itself.
// e2e-victim: a stand-in "blocked app" for the emulator test. Never shipped.
include(":core", ":app", ":e2e-victim")
