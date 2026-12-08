// The editor module host's standard look (docs/editor-module-api.md, IDE-41): the program's windows (runEditor), its
// title bar with the menu, tabs and undo buttons, the docks drawn, Preferences and the keyboard shortcuts' windows, and
// the console and history panels. A program on the host's core that draws these its own way leaves it out. dittoCAD's
// app and the standalone IDE run on it; the moonshine editor takes its parts. `./gradlew editorLayers` keeps the
// engine out of it.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

// The docks, the console and history panels and the window's body are common code; the desktop's windows are the
// JVM's, a browser page's frame its own (docs/multiplatform.md, landing 6).
kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }

    sourceSets {
        commonMain.dependencies {
            api(project(":editor-module-host"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            // A module to run on it.
            implementation(project(":editor-module-sample"))
        }
        wasmJsTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest.dependencies {
            // Its window's screen drawn headless, as the person sees it.
            implementation(libs.compose.ui.test)
            for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos.x64, libs.skiko.macos.arm64)) runtimeOnly(skiko)
        }
    }
}

ditto.gradle.WasmSkiko.add(project, libs.versions.skiko.get())
