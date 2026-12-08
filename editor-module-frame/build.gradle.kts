// The editor module host's standard look (docs/editor-module-api.md, IDE-41): the program's windows (runEditor), its
// title bar with the menu, tabs and undo buttons, the docks drawn, Preferences and the keyboard shortcuts' windows, and
// the console and history panels. A program on the host's core that draws these its own way leaves it out. dittoCAD's
// app and the standalone IDE run on it; the moonshine editor takes its parts. `./gradlew editorLayers` keeps the
// engine out of it.
plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(project(":editor-module-host"))
    testImplementation(kotlin("test"))
    // A module to run on it.
    testImplementation(project(":editor-module-sample"))
    // Its window's screen drawn headless, as the person sees it.
    testImplementation(libs.compose.ui.test)
    for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos.x64, libs.skiko.macos.arm64)) testRuntimeOnly(skiko)
}
