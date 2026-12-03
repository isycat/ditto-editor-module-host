// Where the toolkit's and the program's native libraries load from (NativeLibraries): an app's folder, a class path folder, or a game
// project's build folder. No dependencies: crash reports, audio, rendering and the IDE all load through it.
plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    testImplementation(kotlin("test"))
}
