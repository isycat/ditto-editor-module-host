// The system's shell, for every program that has a window: on Windows, the taskbar id a program claims as it
// starts (AppUserModel), and the splash a single-file app's launcher shows (LauncherSplash); on every system, the kinds
// of file a program opens as its own (FileType, FileOpener) and its registering itself their opener (FileAssociations),
// through each system's own registry or database, its other parts on Windows alone. A native program (IDE-63) has
// what a host asks of the shell: Outside, showing a file in the file manager, the person's documents directory.
plugins {
    kotlin("multiplatform")
}

kotlin {
    jvmToolchain(21)
    jvm()
    // The kinds of file a program opens (FileType, FileOpener) are known wherever its interface is drawn, a browser page's included.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }
    macosArm64()
    linuxX64 {
        // libcurl, loaded as the program runs, for the web's reads (Web).
        compilations.getByName("main").cinterops { create("curl") { definitionFile.set(file("src/nativeInterop/cinterop/curl.def")) } }
    }
    mingwX64()
    // A path read the same on macOS and Linux (stat); the file manager each system's own. The JVM and the native systems
    // share what a page has not: the places a file picker lists (SystemPlaces).
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("desktop") {
                withJvm()
                group("native") {
                    group("posix") {
                        group("apple") { withApple() }
                        group("linux") { withLinux() }
                    }
                }
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            // The launcher splash's kept bar times, written whole; paths a native program is given.
            implementation(project(":toolkit-files"))
        }
        jvmMain.dependencies {
            // toolkit-keeper, which ends a program's processes once it has ended on Linux and macOS (OwnProcesses).
            runtimeOnly(project(":toolkit-single-native"))
            // Windows' shell32 and ole32, bound by JNA, loaded on Windows alone.
            implementation(libs.jna.platform)
            // Windows' shell32, told the file associations changed (FileAssociations), through LWJGL.
            implementation(project(":toolkit-lwjgl"))
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
        }
        getByName("desktopTest").dependencies {
            implementation(kotlin("test"))
        }
        nativeTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
