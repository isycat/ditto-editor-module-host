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
    wasmJs {
        browser {
            // The common tests run on the JVM (jvmTest). Their browser bundle needs Skia's wasm loader (skiko.mjs),
            // which only a Compose web program's own build supplies; until the tests take it, they do not run in a browser.
            testTask { enabled = false }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api("org.jetbrains.compose.foundation:foundation:${libs.versions.compose.get()}")
            // Every text the widgets show is translatable, and every program on them shares one current language (tr).
            api(project(":toolkit-text"))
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
