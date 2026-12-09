// The editor module API's content (docs/module-api-split.md): what a module draws, in the host's own runtime. Its
// documents' content, panels, layers, bar items and Preferences pages, icons and menus, over the declarations
// (editor-module-api), which it carries. A module depends on this; a part of a module in another runtime on the
// declarations alone.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

// Common code, for modules and hosts on the JVM, natively and in a browser; the desktop's drag and drop and app icons
// are the JVM's.
kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }
    // Native desktops: macOS on Compose's own publication, Linux and Windows on compose-native's (ditto.gradle.ComposeNativeVariants).
    macosArm64()
    linuxX64()
    mingwX64()

    sourceSets {
        commonMain.dependencies {
            api(project(":editor-module-api"))
            api(project(":toolkit-widgets"))
            // Keys and the keymap every program with tabs shares, which commands are bound in, and Preferences pages.
            api(project(":toolkit-app-shell"))
            api("org.jetbrains.compose.foundation:foundation:${libs.versions.compose.get()}")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmMain.dependencies {
            api(project(":toolkit-ui"))
        }
        // The app icons' test draws them, which takes Skia's native code for the system it runs on.
        jvmTest.dependencies {
            for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos.x64, libs.skiko.macos.arm64)) runtimeOnly(skiko)
        }
    }
}

ditto.gradle.WasmSkiko.add(project, libs.versions.skiko.get())
