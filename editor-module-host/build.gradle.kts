// The engine-free editor host (docs/editor-module-api.md): what runs editor modules as a program, with no game engine
// in it. The registry of what modules add as they install, the settings every program keeps, the window's bounds,
// the crash copies, the documents open, the program's windows (runEditor), its docks and its console and history
// panels (ED-16 landing 8). dittoCAD's app runs on it; the moonshine editor holds it for what every module adds.
// `./gradlew editorLayers` keeps the engine out of it.
plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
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
