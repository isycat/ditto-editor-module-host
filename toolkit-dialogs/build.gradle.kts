// The system's own file dialogs, for every desktop the toolkit runs on: which file to open or save to, which directory
// to work in (docs/native-services.md, part 1). The JVM's through nativefiledialog-extended; Linux's through
// xdg-desktop-portal, Windows' Common Item Dialogs and macOS's open and save panels natively. What a window draws of its
// own (toolkit-ui's FilePicker) answers through the same interface.
plugins {
    kotlin("multiplatform")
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

    sourceSets {
        commonMain.dependencies {
            // Paths, as every file the dialogs answer with.
            api(project(":toolkit-files"))
            // The dialogs of the window being composed (LocalFileDialogs).
            api(libs.compose.runtime)
            api(libs.kotlinx.coroutines.core)
        }
        jvmMain.dependencies {
            // nativefiledialog-extended through LWJGL, and the window a dialog belongs to (AwtHandles).
            implementation(project(":toolkit-lwjgl"))
            implementation(libs.lwjgl.nfd)
            for (natives in listOf("natives-windows", "natives-linux", "natives-macos", "natives-macos-arm64")) runtimeOnly("org.lwjgl:lwjgl-nfd:${libs.versions.lwjgl.get()}:$natives")
        }
        // The main thread's queue, which a dialog's modal loop runs from (SystemFileDialogs.mingw.kt).
        mingwX64Main.dependencies {
            implementation("org.jetbrains.compose.ui:ui-util:${libs.versions.compose.get()}")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        mingwX64Test.dependencies {
            implementation("org.jetbrains.compose.ui:ui-util:${libs.versions.compose.get()}")
        }
    }
}
