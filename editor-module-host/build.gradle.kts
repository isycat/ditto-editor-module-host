// The engine-free editor host's core (docs/editor-module-api.md): what runs editor modules, with no look of its own and
// no game engine in it. The registry of what modules add as they install, the settings every program keeps, the
// documents open and their tabs, undo, the commands, the docks' layout and the crash copies. A program draws it its own
// way, or takes the standard look, editor-module-frame (IDE-41). `./gradlew editorLayers` keeps the engine out of it.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

// Common code, for programs on the JVM and in a browser (docs/multiplatform.md, landing 5); the desktop's file walk,
// crash copies and window bounds are the JVM's, the browser's file store its own.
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
            api(project(":editor-module-api-ui"))
            // Its documents open and save off the interface's thread.
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            // A module to run on it.
            implementation(project(":editor-module-sample"))
            implementation(libs.kotlinx.coroutines.test)
        }
        nativeMain.dependencies {
            // The file manager and documents directory, each system's own (toolkit.shell.Outside).
            implementation(project(":toolkit-shell"))
            implementation(libs.atomicfu)
        }
        jvmTest.dependencies {
            // Its window's screen drawn headless, as the person sees it.
            implementation(libs.compose.ui.test)
            for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos.x64, libs.skiko.macos.arm64)) runtimeOnly(skiko)
        }
    }
}

ditto.gradle.WasmSkiko.add(project, libs.versions.skiko.get())
