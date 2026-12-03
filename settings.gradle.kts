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
        // v1.6.29: Cafe Bazaar's official BazaarUpdater SDK is
        // published on JitPack, not on Maven Central.
        maven { url = uri("https://jitpack.io") }
    }
}
rootProject.name = "aramis-beauty"
include(":app")
