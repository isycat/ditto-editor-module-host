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
    linuxX64()
    mingwX64()

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            // Files written whole and read, and what the system gives a program. A module of the host is named this way.
            implementation(HostModules.of(project, "toolkit-files"))
        }
        jvmMain.dependencies {
            // The systems' credential stores.
            implementation(libs.jna.platform)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
