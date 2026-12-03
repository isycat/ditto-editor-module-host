// The editor's module API (docs/editor-module-api.md): what any editor module builds against to join an editor made of
// modules and to run as an app of its own, with no game engine in it. Documents, save state, undo, keys and keymap,
// commands, panels, preferences and the log. moonshine's engine adds its part on top (moonshine-editor-engine-api);
// another program, as dittoCAD, builds its modules on this alone. `./gradlew editorLayers` keeps the engine out of it.
plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(project(":toolkit-ui"))
    // Keys and the keymap every program with tabs shares, which commands are bound in.
    api(project(":toolkit-app-shell"))
    // Preferences, which a document's context hands its module.
    api(project(":toolkit-files"))
    api(libs.compose.foundation)
    testImplementation(kotlin("test"))
    // The app icons' test draws them, which takes Skia's native code for the system it runs on.
    testRuntimeOnly(libs.skiko.windows)
    testRuntimeOnly(libs.skiko.linux)
    testRuntimeOnly(libs.skiko.macos.x64)
    testRuntimeOnly(libs.skiko.macos.arm64)
}
