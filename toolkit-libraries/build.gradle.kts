// Where the toolkit's and the program's native libraries load from (NativeLibraries): on the JVM an app's directory, a
// class path directory, or a game project's build directory; natively the program's directory, loaded through the
// system's own loader (NativeLibrary). Crash reports, audio, rendering and the IDE all load through it.
plugins {
    kotlin("multiplatform")
}

// The platform's names are common code; finding a library is each runtime's own (docs/native-services.md, part 3).
kotlin {
    jvmToolchain(21)
    jvm()
    macosArm64()
    linuxX64()
    mingwX64()
    // A native library loads through POSIX's dlopen on macOS and Linux, Windows' own loader on Windows.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("native") {
                group("posix") {
                    group("apple") { withApple() }
                    group("linux") { withLinux() }
                }
            }
        }
    }

    sourceSets {
        // The program's directory, which a native program's libraries are in (programDirectory()).
        nativeMain.dependencies {
            implementation(project(":toolkit-files"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
