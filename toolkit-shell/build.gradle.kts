// The system's shell, for every program that has a window: on Windows, the taskbar id a program claims as it
// starts (AppUserModel), and the splash a single-file app's launcher shows (LauncherSplash); on every system, the kinds
// of file a program opens as its own (FileType, FileOpener) and its registering itself their opener (FileAssociations),
// through each system's own registry or database, its other parts on Windows alone.
plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // Windows' shell32 and ole32, bound by JNA, loaded on Windows alone.
    implementation(libs.jna.platform)
    // The launcher splash's kept bar times, written whole.
    implementation(project(":toolkit-files"))
    // Windows' shell32, told the file associations changed (FileAssociations), through LWJGL.
    implementation(project(":toolkit-lwjgl"))
    testImplementation(kotlin("test"))
}
