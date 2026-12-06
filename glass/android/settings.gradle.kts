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

rootProject.name = "argus-glass"
include(":core", ":desk")
// GLASS_CORE_ONLY=1: Android SDK olmadan yalnızca saf Kotlin çekirdeği derlenir ve test edilir.
if (System.getenv("GLASS_CORE_ONLY") == null) {
    include(":app")
}
