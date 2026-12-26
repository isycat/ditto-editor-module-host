import ditto.gradle.opensWindows

// A web page as a view (docs/webview.md): on the desktop the system's own web engine draws it, in a process of its own
// (toolkit-webview-native's toolkit-web, a program for each system), its pictures and its input passed through that
// program's standard output and input. In a browser page it is a frame of the browser's, under the interface's canvas.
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
    // The desktop's programs, the JVM's and the native ones, draw a page with toolkit-web.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("desktop") {
                withJvm()
                group("native")
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            // The menus a page's choices open in, the pointers, the wheel's lines and whose the text keys are.
            api(project(":toolkit-widgets"))
            implementation(project(":toolkit-files"))
            implementation(libs.kotlinx.serialization.json)
        }
        getByName("desktopMain").dependencies {
            implementation(project(":toolkit-shell"))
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
        // The view on a page of the browser's own, its interface drawn on a canvas as a program's (PageViewTest).
        wasmJsTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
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
