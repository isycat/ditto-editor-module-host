// Bug reports a person files from a program (F12): kept on their machine, listed and triaged through a CLI
// and a Kotlin API, apart from the interface that files them (toolkit-widgets' BugReportLayer). What a report holds and
// what files one are common code; the directory reports are kept in is the desktop's (BugReports).
plugins {
    kotlin("multiplatform")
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
            // Each report's files written whole, and submitted through the shell's HTTP client and browser opener.
            implementation(project(":toolkit-files"))
            implementation(project(":toolkit-shell"))
            implementation(libs.kotlinx.serialization.json)
        }
        nativeMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
        }
        wasmJsTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
