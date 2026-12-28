// Files written whole and the preferences programs keep, apart from the engine and the interface.
plugins {
    kotlin("multiplatform")
}

// Paths, the file store and preferences are common code (docs/multiplatform.md, landing 2); files written whole on a
// desktop, ignore rules and the product's directories are the JVM's.
kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }
    macosArm64()
    linuxX64()
    mingwX64()
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    // Native systems share one file store; its C calls are POSIX's on macOS and Linux, Windows' own on Windows.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            // What has the computer's disk to call waiting (Disk): the JVM and every native system, not a browser.
            group("disk") {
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
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmMain.dependencies {
            // Windows' rename with POSIX semantics, which replaces a file being read (AtomicFiles), through kernel32.
            implementation(project(":toolkit-lwjgl"))
        }
        jvmTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        wasmJsTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        nativeTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

// Windows: a library with this module's code in it, which a test loads from a directory of its own, as a program loads a
// plugin (ProgramDirectoryTest).
kotlin.mingwX64 {
    binaries.sharedLib("programProbe", listOf(org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.DEBUG)) {
        compilation = compilations.getByName("test")
        val library = outputFile
        val link = linkTaskProvider
        tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().matching { it.name == "mingwX64Test" }.configureEach {
            dependsOn(link)
            inputs.file(library)
            environment("PROGRAM_PROBE", library.absolutePath)
        }
    }
}
