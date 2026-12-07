rootProject.name = "ditto-build-logic"

dependencyResolutionManagement {
    repositories {
        // Google's mirror of Maven Central first, then the Plugin Portal, Central last (as moonshine's root settings).
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        gradlePluginPortal()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}
