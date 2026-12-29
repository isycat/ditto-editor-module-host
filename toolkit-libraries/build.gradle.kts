// Where the toolkit's and the program's native libraries load from (NativeLibraries): on the JVM an app's directory, a
// class path directory, or a game project's build directory; natively the program's directory, loaded through the
// system's own loader (NativeLibrary). Crash reports, audio, rendering and the IDE all load through it.
plugins {
    kotlin("multiplatform")
    id("com.isycat.native")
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

/*
 * A Rust library as a module's build makes one (ditto.gradle.CargoLibrary), and that it loads on every Linux the C ones do:
 * linked by the build machine's own compiler it asked for that machine's glibc (EDITOR-35).
 */
val cargoProbe by tasks.registering(ditto.gradle.CargoLibrary::class) {
    description = "Builds a small Rust library, to check how Rust libraries are linked."
    crate.set(layout.projectDirectory.dir("src/cargoProbe"))
    sources.from(fileTree("src/cargoProbe") { exclude("target/**") })
    crateLibrary.set("cargo_probe")
    library.set("cargo-probe")
    resourcePath.set("probe")
    output.set(layout.buildDirectory.dir("cargo-probe"))
    targetDirectory.set(layout.buildDirectory.dir("cargo"))
}
val oldestGlibc by tasks.registering(ditto.gradle.OldestGlibcCheck::class) {
    description = "Checks that a Rust library built here loads on the oldest Linux the host runs on."
    group = "verification"
    libraries.from(cargoProbe)
}
// On Linux alone, as the libraries of the other systems name no glibc.
if (ditto.gradle.ZigToolchain.platform().startsWith("linux")) tasks.named("check") { dependsOn(oldestGlibc) }
