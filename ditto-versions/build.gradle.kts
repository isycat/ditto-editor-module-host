// The one list of versions a program on the host takes (a Gradle version catalog, com.isycat:ditto-versions): the host's
// modules, compose-lib, Compose and Skia, each at the version this host was built and tested on. README, section 1.
plugins {
    `version-catalog`
}

val githubModules = setOf("ditto-components-github-engine", "ditto-components-github")
// A fix of the GitHub modules alone (docs/github-module.md) goes out with the list of the host it is for, as that was published,
// and only their version in it new.
val githubVersion: String? = providers.gradleProperty("githubVersion").orNull

if (githubVersion != null) catalog {
    versionCatalog {
        from(files(ditto.gradle.HostModules.publishedList(project)))
        version("ditto-components-github", githubVersion)
        githubModules.forEach { library(it, "com.isycat", it).versionRef("ditto-components-github") }
    }
} else catalog {
    versionCatalog {
        version("host", project.version.toString())
        // The GitHub modules' own, the host's but for a fix of theirs alone.
        if (githubModules.any { ditto.gradle.HostModules.hasCode(rootProject.project(it)) }) version("ditto-components-github", project.version.toString())
        // The parts and Compose under names of their own, which a program can give another version.
        version("compose-lib", libs.versions.ditto.parts.get())
        version("compose-kmp", libs.versions.composekmp.get())
        version("compose", libs.versions.compose.get())
        version("skiko", libs.versions.skiko.get())

        // Every module the host publishes, so that a new one is in the list by itself.
        rootProject.subprojects.filter { it != project && it.plugins.hasPlugin("maven-publish") }.forEach {
            library(it.name, "com.isycat", it.name).versionRef(if (it.name in githubModules) "ditto-components-github" else "host")
        }
        // The programs' build logic, a build of its own with the same version: its plugins, and its classes for a build's own.
        plugin("isycat-native", "com.isycat.native").versionRef("host")
        plugin("isycat-packaging", "com.isycat.packaging").versionRef("host")
        library("ditto-build-logic", "com.isycat", "ditto-build-logic").versionRef("host")

        library("compose-lib-ditto", "com.isycat.compose", "compose-lib-ditto").versionRef("compose-lib")
        library("compose-lib", "com.isycat.compose", "compose-lib").versionRef("compose-lib")

        // Compose for every target: isycat's build for native Linux and Windows, which leads the others to JetBrains'.
        listOf("foundation", "ui", "ui-util").forEach { library("compose-$it", "com.isycat.compose", it).versionRef("compose-kmp") }
        library("compose-runtime", "org.jetbrains.compose.runtime", "runtime").versionRef("compose")
        library("compose-ui-test", "org.jetbrains.compose.ui", "ui-test").versionRef("compose")

        // Skia itself, at the version Compose brings.
        library("skiko", "com.isycat.compose", "skiko").withoutVersion()
        // Skia's native code, for the systems a Java program runs on, and for a page.
        listOf("windows-x64", "linux-x64", "macos-x64", "macos-arm64").forEach {
            library("skiko-$it", "org.jetbrains.skiko", "skiko-awt-runtime-$it").versionRef("skiko")
        }
        library("skiko-web", "org.jetbrains.skiko", "skiko-wasm-js").versionRef("skiko")
    }
}

publishing {
    publications.create<MavenPublication>("maven") { from(components["versionCatalog"]) }
}
