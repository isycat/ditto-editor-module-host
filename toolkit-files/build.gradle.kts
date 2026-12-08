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
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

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
    }
}
