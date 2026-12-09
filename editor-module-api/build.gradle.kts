// The editor module API's declarations (docs/module-api-split.md): what a module is and declares, as data and calls,
// with no interface. Ids, file types, commands, keys, documents as data (title, unsaved changes, undo, saving), services
// and the log. Compose's runtime alone (snapshot state), so it builds for every target, native Linux and Windows
// included, and a module's part in another runtime builds on it. What a module draws is editor-module-api-ui's.
// moonshine's engine adds its part on top (moonshine-editor-engine-api); `./gradlew editorLayers` keeps the engine out.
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
            // Keys, their chords and the keymap, and undo.
            api(project(":toolkit-model"))
            // Paths, the file store and preferences, which a module's context hands it.
            api(project(":toolkit-files"))
            api(libs.compose.runtime)
            api(libs.kotlinx.coroutines.core)
        }
        nativeMain.dependencies {
            implementation(libs.atomicfu)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
