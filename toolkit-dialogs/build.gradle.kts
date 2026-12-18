// The system's own file dialogs, for every desktop the toolkit runs on: which file to open or save to, which directory
// to work in (docs/native-services.md, part 1), through nativefiledialog-extended on the JVM. What a window draws of its
// own (toolkit-ui's FilePicker) answers through the same interface.
plugins {
    kotlin("multiplatform")
}

kotlin {
    jvmToolchain(21)
    jvm()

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
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
