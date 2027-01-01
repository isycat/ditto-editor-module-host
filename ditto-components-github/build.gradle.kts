import ditto.gradle.HostModules

// The git panel and its dialogs, on the host's look and over the engine (ditto-components-github-engine), which it brings (docs/github-module.md).
// For programs that name it; nothing of the host stands on it.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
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
            api(project(":ditto-components-github-engine"))
            // The host with its standard look, compose-lib's parts and Compose. A module of the host is named this way.
            api(HostModules.of(project, "editor-module-frame"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest { kotlin.srcDir("../ditto-components-github-engine/src/standIn/kotlin") }
        jvmTest.dependencies {
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.compose.ui.test)
            implementation(libs.kotlinx.coroutines.swing)
            for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos.x64, libs.skiko.macos.arm64)) runtimeOnly(skiko)
        }
    }
}

// Skia's wasm runtime beside the browser tests' bundle.
ditto.gradle.WasmSkiko.add(project, libs.versions.skiko.get())
