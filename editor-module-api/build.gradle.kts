// The editor's module API (docs/editor-module-api.md): what any editor module builds against to join an editor made of
// modules and to run as an app of its own, with no game engine in it. Documents, save state, undo, keys and keymap,
// commands, panels, preferences and the log. moonshine's engine adds its part on top (moonshine-editor-engine-api);
// another program, as dittoCAD, builds its modules on this alone. `./gradlew editorLayers` keeps the engine out of it.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

// The API is common code, for modules and hosts on the JVM and in a browser (docs/multiplatform.md, landing 4); the
// desktop's drag and drop, app icons, log files and frame records are the JVM's.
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
            api(project(":toolkit-widgets"))
            // Keys and the keymap every program with tabs shares, which commands are bound in.
            api(project(":toolkit-app-shell"))
            // Paths, the file store and preferences, which a document's context hands its module.
            api(project(":toolkit-files"))
            api("org.jetbrains.compose.foundation:foundation:${libs.versions.compose.get()}")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmMain.dependencies {
            api(project(":toolkit-ui"))
        }
        nativeMain.dependencies {
            implementation(libs.atomicfu)
        }
        // The app icons' test draws them, which takes Skia's native code for the system it runs on.
        jvmTest.dependencies {
            for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos.x64, libs.skiko.macos.arm64)) runtimeOnly(skiko)
        }
    }
}

ditto.gradle.WasmSkiko.add(project, libs.versions.skiko.get())
