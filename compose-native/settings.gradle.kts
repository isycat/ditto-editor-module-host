// Compose's UI for the native desktops JetBrains does not publish it for (linuxX64, mingwX64): its own sources at the
// release the host uses, with the files each system needs of its own, built as com.isycat.compose
// (docs/editor-module-native.md). Run from the host's root: ./gradlew -p compose-native <task>.
rootProject.name = "compose-native"

pluginManagement {
    // The build logic the host builds with: the Linux desktop libraries linuxX64 binds and links (ditto.gradle.LinuxLibraries).
    includeBuild("../ditto-build-logic")
    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        gradlePluginPortal()
        mavenCentral()
    }
    val kotlin = Regex("""(?m)^kotlin\s*=\s*"([^"]+)"""").find(file("../gradle/libs.versions.toml").readText())?.groupValues?.get(1)
        ?: throw GradleException("gradle/libs.versions.toml names no kotlin version")
    plugins {
        kotlin("multiplatform") version kotlin
        kotlin("plugin.compose") version kotlin
    }
}

plugins {
    kotlin("multiplatform") apply false
    kotlin("plugin.compose") apply false
}

dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { google() }
            filter { includeGroupByRegex("""androidx\..*""") }
        }
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
    versionCatalogs { create("libs") { from(files("../gradle/libs.versions.toml")) } }
}

include(
    ":ui-util", ":ui-geometry", ":ui-unit", ":ui-graphics", ":ui-text", ":ui-skiko", ":ui-backhandler", ":ui",
    ":animation-core", ":foundation-layout", ":animation", ":foundation", ":skiko",
)

// A module with no files of its own (all Compose's) has no directory in git: Gradle wants one to build in.
rootProject.children.forEach { it.projectDir.mkdirs() }
