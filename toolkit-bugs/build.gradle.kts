// Bug reports a person files from a program (F12): kept on their machine, listed and triaged through a CLI
// and a Kotlin API, apart from the interface that files them (toolkit-ui's BugReportLayer).
plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // Each report's files written whole, so a listing never reads half of one.
    implementation(project(":toolkit-files"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(kotlin("test"))
}
