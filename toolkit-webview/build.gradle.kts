import ditto.gradle.opensWindows

// The system's own web engine as a view (docs/webview.md): WebView draws a page as the person's browser would, in a
// process of its own (toolkit-webview-native's toolkit-web, a program for each system), its pictures and its input passed
// through that program's standard output and input. A browser page has no other process: there WebView says so.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }
    macosArm64()
    linuxX64()
    mingwX64()

    sourceSets {
        commonMain.dependencies {
            // The menus a page's choices open in, the pointers, the wheel's lines and whose the text keys are.
            api(project(":toolkit-widgets"))
            implementation(project(":toolkit-shell"))
            implementation(project(":toolkit-files"))
            implementation(libs.kotlinx.serialization.json)
        }
        jvmMain.dependencies {
            // toolkit-web, for every system, which the program is written out of (toolkit.shell.PackedProgram).
            runtimeOnly(project(":toolkit-webview-native"))
        }
        nativeMain.dependencies {
            // Which system it is (NativeLibraries.platform).
            implementation(project(":toolkit-libraries"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            implementation(libs.compose.ui.test)
            implementation(libs.kotlinx.coroutines.swing)
            runtimeOnly(libs.skiko.windows)
            runtimeOnly(libs.skiko.linux)
            runtimeOnly(libs.skiko.macos.x64)
            runtimeOnly(libs.skiko.macos.arm64)
        }
    }
}

// Skia's wasm runtime beside the browser tests' bundle, which the widgets' code imports there.
ditto.gradle.WasmSkiko.add(project, libs.versions.skiko.get())

// The tests draw a page with this system's own engine, which on Linux needs a display though it opens no window on it.
tasks.named("jvmTest") { opensWindows() }
