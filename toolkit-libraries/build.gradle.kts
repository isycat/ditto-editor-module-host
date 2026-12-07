// Where the toolkit's and the program's native libraries load from (NativeLibraries): an app's directory, a class path directory, or a game
// project's build directory. No dependencies: crash reports, audio, rendering and the IDE all load through it.
plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    testImplementation(kotlin("test"))
}
