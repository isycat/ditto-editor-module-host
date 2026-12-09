// What a program declares and keeps as data, with no interface: keys, their chords and the keymap, and undo
// (docs/module-api-split.md). Compose's runtime alone (snapshot state), which every Kotlin target has, so it builds for
// every target, native Linux and Windows included, and a module's part in another runtime can use it.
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
            api(project(":toolkit-text"))
            // The keymap's file is a preference.
            api(project(":toolkit-files"))
            api(libs.compose.runtime)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
