pluginManagement {
    repositories {
        // isycat's Gradle plugins, from isycat's repository alone.
        exclusiveContent {
            forRepository { maven("https://repo.isycat.com") }
            filter { includeGroupAndSubgroups("com.isycat.enhanced-maven-publish"); includeModule("com.isycat", "enhanced-maven-publish") }
        }
        // Google's mirror of Maven Central before the portal, which sends on to Central (as the host's root settings).
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        gradlePluginPortal()
    }
}

rootProject.name = "ditto-build-logic"

dependencyResolutionManagement {
    repositories {
        // Google's mirror of Maven Central first, then the Plugin Portal, Central last (as the host's root settings).
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        gradlePluginPortal()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}
