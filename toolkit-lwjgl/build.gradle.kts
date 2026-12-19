plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(21)
}

/** Native libraries for every PC platform the toolkit runs on; packaging keeps those of the platform it packages on. */
val lwjglNatives = listOf("natives-windows", "natives-linux", "natives-macos", "natives-macos-arm64")

dependencies {
    api(libs.lwjgl.core)
    // The pictures a view shares with the interface (SharedPictures), which the interface's OpenGL imports through LWJGL.
    api(project(":toolkit-pictures"))
    // AWT's native interface, which gives an AWT window's native handle (AwtHandles).
    implementation(libs.lwjgl.jawt)
    for (natives in lwjglNatives) runtimeOnly("org.lwjgl:lwjgl:${libs.versions.lwjgl.get()}:$natives")
    testImplementation(kotlin("test"))
}
