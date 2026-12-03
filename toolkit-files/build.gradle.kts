// Files written whole and the preferences programs keep, apart from the engine and the interface.
plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // Windows' rename with POSIX semantics, which replaces a file being read (AtomicFiles), through kernel32.
    implementation(project(":toolkit-lwjgl"))
    testImplementation(kotlin("test"))
}
