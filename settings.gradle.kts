rootProject.name = "editor-module-host"

pluginManagement {
    // The native plugin (com.isycat.native: Zig, Cargo, the Kotlin/Native targets, the pinned toolchains) and the display
    // tests open windows on.
    includeBuild("ditto-build-logic")
    repositories {
        // isycat's Gradle plugins, from isycat's repository alone.
        exclusiveContent {
            forRepository { maven("https://repo.isycat.com") }
            filter { includeGroupAndSubgroups("com.isycat.enhanced-maven-publish"); includeModule("com.isycat", "enhanced-maven-publish") }
        }
        // Google's mirror of Maven Central first: Central answers a build resolving many artifacts at once with 429.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        gradlePluginPortal()
        mavenCentral()
    }
    // Kotlin's plugins at the catalog's version, which this block cannot read as `libs`.
    val kotlin = Regex("""(?m)^kotlin\s*=\s*"([^"]+)"""").find(file("gradle/libs.versions.toml").readText())?.groupValues?.get(1)
        ?: throw GradleException("gradle/libs.versions.toml names no kotlin version")
    plugins {
        kotlin("multiplatform") version kotlin
        kotlin("jvm") version kotlin
        kotlin("plugin.compose") version kotlin
        kotlin("plugin.serialization") version kotlin
    }
}

plugins {
    // Kotlin's plugins on the settings' class path, shared by every module's build script.
    kotlin("multiplatform") apply false
    kotlin("jvm") apply false
    kotlin("plugin.compose") apply false
    kotlin("plugin.serialization") apply false
}

dependencyResolutionManagement {
    repositories {
        // Compose's AndroidX libraries are published only to Google's repository: those groups come from it alone.
        exclusiveContent {
            forRepository { google() }
            filter { includeGroupByRegex("""androidx\..*""") }
        }
        // isycat's libraries (fluent-kotlin, toolkit-text's catalogs) come from isycat's repository alone, and nothing
        // else is asked of it.
        exclusiveContent {
            forRepository { maven("https://repo.isycat.com") }
            filter { includeGroupAndSubgroups("com.isycat") }
        }
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

// The editor module API, the host's core and its standard look.
include(":editor-module-api")
include(":editor-module-api-ui")
include(":editor-module-bridge")
include(":editor-module-host")
include(":editor-module-frame")
// A module on the API alone, which the tests and the browser host app run; not published.
include(":editor-module-sample")
// A minimal program on the host in a browser page, showing the sample module; not published.
include(":editor-module-browser-app")
include(":editor-module-desktop-app")
// The toolkit they stand on.
include(":toolkit-libraries")
include(":toolkit-crash")
include(":toolkit-crash-native")
include(":toolkit-bugs")
include(":toolkit-pictures")
include(":toolkit-lwjgl")
include(":toolkit-shell")
include(":toolkit-files")
include(":toolkit-text")
include(":toolkit-frames")
include(":toolkit-dialogs")
include(":toolkit-ui")
include(":toolkit-model")
include(":toolkit-widgets")
include(":toolkit-app-shell")
// A program's own updates, signed, from its GitHub releases; for any program, on the host or not.
include(":toolkit-updates")
// The system's web engine as a view, and the program each system's runs in.
include(":toolkit-webview")
include(":toolkit-webview-native")
// Projects kept in git and on GitHub, for the programs that name it: nothing of the host stands on it (docs/github-module.md).
include(":ditto-components-github-engine")
include(":ditto-components-github")
include(":toolkit-single-native")
include(":toolkit-package")
// The agent every test runs with: no test window takes the focus, a hung test is stopped with its stacks.
include(":toolkit-test-agent")
// The versions of all of it, and of what it is built on, as one list for programs (a Gradle version catalog).
include(":ditto-versions")
