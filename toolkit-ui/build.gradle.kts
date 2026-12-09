// The interface kit, apart from the engine: its theme, widgets, icons and native dialogs, which the editor and
// tools built without the engine (the standalone IDE) share.
plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(libs.compose.foundation)
    // The theme and widgets, which build for the browser too; this module gives them the desktop's windows (DesktopWidgets).
    api(project(":toolkit-widgets"))
    // LWJGL's set-up, first, and its bindings for the native file dialogs and Windows' window frames.
    implementation(project(":toolkit-lwjgl"))
    // Atomic saving, for the opening card's timings.
    implementation(project(":toolkit-files"))
    // The bug reports F12 files from any window (BugReportLayer), and what each says it came from.
    api(project(":toolkit-bugs"))
    // The crashes since a program last ran, which its first window shows (LastCrashNotice).
    api(project(":toolkit-crash"))
    implementation(libs.lwjgl.jawt)
    // Windows' shell: the taskbar id each app claims as it starts (AppUserModel), which its windows name too.
    api(project(":toolkit-shell"))
    implementation(libs.kotlinx.coroutines.swing)
    // When frames run: the scheduler shared by every platform (docs/frames.md).
    implementation(project(":toolkit-frames"))
    // The product's desktop program (<product>-desktop), which an app run off the screen on Windows starts again on a private desktop through (PrivateDesktop).
    runtimeOnly(project(":toolkit-single-native"))
    // The system's own file and directory pickers (nativefiledialog-extended): Windows' with its places down the side.
    implementation(libs.lwjgl.nfd)
    for (natives in listOf("natives-windows", "natives-linux", "natives-macos", "natives-macos-arm64")) runtimeOnly("org.lwjgl:lwjgl-nfd:${libs.versions.lwjgl.get()}:$natives")
    // OpenGL, which the one-window host draws the interface through, on a surface it owns ([toolkit.ui.host.SceneWindow]).
    implementation(libs.lwjgl.opengl)
    for (natives in listOf("natives-windows", "natives-linux", "natives-macos", "natives-macos-arm64")) runtimeOnly("org.lwjgl:lwjgl-opengl:${libs.versions.lwjgl.get()}:$natives")
    // EGL, which makes that OpenGL context on Linux ([toolkit.ui.host.Egl]); the system's own libEGL, so no natives.
    implementation(libs.lwjgl.egl)
    testImplementation(kotlin("test"))
    // The bug report's card driven headless, keys and drags as a person gives them (BugReportLayerTest).
    testImplementation(libs.compose.ui.test)
    for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos.x64, libs.skiko.macos.arm64)) testRuntimeOnly(skiko)
    // Skia's native library for this machine, which the host's tests draw with; applications bring their own.
    "integrationTestRuntimeOnly"(libs.skiko.windows)
    "integrationTestRuntimeOnly"(libs.skiko.linux)
    // The notice drawn off the screen, its work on the interface's thread (CrashNoticeTest).
    "integrationTestImplementation"(libs.kotlinx.coroutines.swing)
    // A single-file app written with its splash and started, its splash's windows checked (LauncherSplashTest).
    "integrationTestImplementation"(project(":toolkit-package"))
    "integrationTestImplementation"(libs.jna.platform)
}

tasks.withType<Test>().configureEach {
    // Windows the tests open stand off every screen: a test never shows anything on the screen of whoever uses the machine.
    systemProperty("toolkit.offScreen", "true")
    // Where MarkupUiTest keeps the pictures it draws for a person to look at: -Ptoolkit.markup.pictures=<dir>.
    providers.gradleProperty("toolkit.markup.pictures").orNull?.let { systemProperty("toolkit.markup.pictures", it) }
}
