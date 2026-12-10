// The widgets, for every platform its interface draws on: the theme, fields, dials, buttons, menus and icons,
// and the undo stack. What differs by platform (where a tip or popup shows) is the platform's: toolkit-ui gives the
// desktop's, as windows of their own; a browser page draws them as layers of its one canvas (WidgetPlatform).
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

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
            api("org.jetbrains.compose.foundation:foundation:${libs.versions.compose.get()}")
            // Every text the widgets show is translatable, and every program on them shares one current language (loc).
            api(project(":toolkit-text"))
            // Undo, which the widgets' edits are steps of.
            api(project(":toolkit-model"))
            // The spell checking's locks, which views' checks away from the frame threads share (SpellSession).
            implementation(libs.atomicfu)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        // Skia's native code, for the tests that set text as the desktop does.
        jvmTest.dependencies {
            runtimeOnly(libs.skiko.windows)
            runtimeOnly(libs.skiko.linux)
            runtimeOnly(libs.skiko.macos.x64)
            runtimeOnly(libs.skiko.macos.arm64)
        }
    }
}

// Skia's wasm runtime beside the browser tests' bundle, which the widgets' code imports there.
ditto.gradle.WasmSkiko.add(project, libs.versions.skiko.get())
