import ditto.gradle.HostModules

// A project's files in git and in a repository on GitHub: the engine, which knows nothing of an interface or of any program
// (docs/github-module.md). For programs that name it; nothing of the host stands on it.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }
    macosArm64()
    linuxX64 {
        // The desktop's store of credentials through libsecret, loaded as the program runs.
        compilations.getByName("main").cinterops { create("secret") { definitionFile.set(file("src/nativeInterop/cinterop/secret.def")) } }
    }
    mingwX64 {
        // The Credential Manager, which Kotlin/Native's own Windows library leaves out.
        compilations.getByName("main").cinterops { create("wincred") { definitionFile.set(file("src/nativeInterop/cinterop/wincred.def")) } }
    }
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    // What a computer has and a page has not (the system's git, its disk, its store of credentials), one code for the JVM
    // and the native systems.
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
            api(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            // Files written whole and read, and what the system gives a program. A module of the host is named this way.
            implementation(HostModules.of(project, "toolkit-files"))
        }
        getByName("desktopMain").dependencies {
            // Requests over the web and the programs a program runs, on each system.
            implementation(HostModules.of(project, "toolkit-shell"))
            // The directory a working copy is kept in.
            api(HostModules.of(project, "toolkit-files"))
        }
        jvmMain.dependencies {
            // The systems' credential stores.
            implementation(libs.jna.platform)
        }
        // The stand-in for GitHub, which the interface's tests use as well.
        commonTest { kotlin.srcDir("src/standIn/kotlin") }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
