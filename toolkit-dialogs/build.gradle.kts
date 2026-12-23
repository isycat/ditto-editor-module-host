// The system's own file dialogs, for every desktop the toolkit runs on: which file to open or save to, which directory
// to work in (docs/native-services.md, part 1). The JVM's through nativefiledialog-extended; Linux's through
// xdg-desktop-portal, Windows' Common Item Dialogs and macOS's open and save panels natively. And the picker a window
// draws of its own (FilePicker), one code for them all, which answers through the same interface.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

kotlin {
    jvmToolchain(21)
    jvm()
    macosArm64()
    linuxX64 {
        // xdg-desktop-portal's FileChooser over GLib's D-Bus client (src/nativeInterop/cinterop).
        compilations.getByName("main").cinterops { create("gio") { definitionFile.set(file("src/nativeInterop/cinterop/gio.def")) } }
    }
    mingwX64 {
        // Its additions to the library's manifest (src/mingwX64Main/klib.manifest): the Windows libraries programs link.
        val manifest = file("src/mingwX64Main/klib.manifest")
        compilations.getByName("main").compileTaskProvider.configure {
            inputs.file(manifest)
            compilerOptions.freeCompilerArgs.addAll("-manifest", manifest.path)
        }
    }
    // Linux and Windows on compose-native's window, one code for both (files dropped on it).
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("native") {
                group("composeNative") {
                    withLinuxX64()
                    withMingwX64()
                }
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            // Paths, as every file the dialogs answer with.
            api(project(":toolkit-files"))
            // The dialogs of the window being composed (LocalFileDialogs).
            api(libs.compose.runtime)
            // What the picker is drawn with, and the system's places it lists down its side.
            api(project(":toolkit-widgets"))
            api(project(":toolkit-shell"))
            api(libs.kotlinx.coroutines.core)
        }
        jvmMain.dependencies {
            // nativefiledialog-extended through LWJGL, and the window a dialog belongs to (AwtHandles).
            implementation(project(":toolkit-lwjgl"))
            implementation(libs.lwjgl.nfd)
            // The picker's state is AWT's event thread's.
            implementation(libs.kotlinx.coroutines.swing)
            for (natives in listOf("natives-windows", "natives-linux", "natives-macos", "natives-macos-arm64")) runtimeOnly("org.lwjgl:lwjgl-nfd:${libs.versions.lwjgl.get()}:$natives")
        }
        // The main thread's queue, which a dialog's modal loop runs from (SystemFileDialogs.mingw.kt).
        mingwX64Main.dependencies {
            implementation("org.jetbrains.compose.ui:ui-util:${libs.versions.compose.get()}")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        // The picker drawn and pressed headless.
        jvmTest.dependencies {
            implementation(libs.compose.ui.test)
            for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos.x64, libs.skiko.macos.arm64)) runtimeOnly(skiko)
        }
        mingwX64Test.dependencies {
            implementation("org.jetbrains.compose.ui:ui-util:${libs.versions.compose.get()}")
        }
    }
}

// compose-native publishes each native desktop's library alone: Compose's common metadata stays JetBrains', which has no
// Linux or Windows window. So the code shared by Linux and Windows on compose-native's window (composeNativeMain)
// compiles into each system's library, as compose-native's own shared code does, never as metadata of its own.
tasks.matching { it.name == "compileComposeNativeMainKotlinMetadata" }.configureEach { enabled = false }
