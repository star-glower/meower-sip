pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
    // One list of versions for both apps.
    versionCatalogs { create("libs") { from(files("../android/gradle/libs.versions.toml")) } }
}
rootProject.name = "MeowerSIP"
