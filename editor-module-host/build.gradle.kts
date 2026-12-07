// The engine-free editor host's core (docs/editor-module-api.md): what runs editor modules, with no look of its own and
// no game engine in it. The registry of what modules add as they install, the settings every program keeps, the
// documents open and their tabs, undo, the commands, the docks' layout and the crash copies. A program draws it its own
// way, or takes the standard look, editor-module-chrome (IDE-41). `./gradlew editorLayers` keeps the engine out of it.
plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    // A module to run on it in tests: its own and the standard look's.
    `java-test-fixtures`
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(project(":editor-module-api"))
    // Its documents open and save off the interface's thread.
    api(libs.kotlinx.coroutines.core)
    testImplementation(kotlin("test"))
    // Its window's screen drawn headless, as the person sees it.
    testImplementation(libs.compose.ui.test)
    for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos.x64, libs.skiko.macos.arm64)) testRuntimeOnly(skiko)
}
