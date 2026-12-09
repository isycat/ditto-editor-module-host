// A module written as another program would write one on the editor module API alone: notes, opened from `.note` files,
// edited with undo and saved. The host's and the standard look's tests run it, and the browser host app shows it. It is
// not published.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }
    // Native desktops: macOS on Compose's own publication, Linux and Windows on compose-native's (ditto.gradle.ComposeNativeVariants).
    macosArm64()
    linuxX64()
    mingwX64()

    sourceSets {
        commonMain.dependencies {
            api(project(":editor-module-api-ui"))
        }
    }
}

ditto.gradle.WasmSkiko.add(project, libs.versions.skiko.get())
