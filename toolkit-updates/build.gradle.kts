// A program's own updates, signed, from its GitHub releases: found, downloaded, checked, put in the program's place and
// started (Updater; docs/updates.md). For any program, however small, on the host or not: it has no interface, and no
// Compose. What a program does about an update it was told of is its own.
plugins {
    kotlin("multiplatform")
}

kotlin {
    jvmToolchain(21)
    jvm()
    macosArm64()
    linuxX64()
    mingwX64()
    // Where a store or a server brings new versions there are none to look for: common code calls it all the same.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }
    js { browser() }
    iosArm64()
    iosSimulatorArm64()

    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyHierarchyTemplate {
        common {
            group("desktop") {
                withJvm()
                group("desktopNative") {
                    withMingwX64()
                    group("posix") {
                        withMacosArm64()
                        withLinuxX64()
                    }
                }
            }
            group("elsewhere") {
                withWasmJs()
                withJs()
                withIosArm64()
                withIosSimulatorArm64()
            }
        }
    }
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
        }
        getByName("desktopMain").dependencies {
            // The disk, the web and the programs a program starts, on each system.
            implementation(project(":toolkit-files"))
            implementation(project(":toolkit-shell"))
            // GitHub's list of releases, and a release's signed manifest.
            implementation(libs.kotlinx.serialization.json)
        }
        getByName("desktopTest").dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            // Releases signed as a program's are (UpdaterTest).
            implementation(project(":toolkit-package"))
        }
    }
}
