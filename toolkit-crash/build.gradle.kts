// Crash reports: the breadcrumbs a program keeps as it runs, the reports a crash leaves, gathered on the next
// launch, and the in-process native crash handler (toolkit-crash-native), loaded where its jar is on the class path.
plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // Where its native handler loads from.
    implementation(project(":toolkit-libraries"))
    // Where its reports go: the install's directory, else the person's product directory.
    implementation(project(":toolkit-files"))
    // The native handler, in a jar of its own: a dedicated server, which ships no native code, leaves it out.
    runtimeOnly(project(":toolkit-crash-native"))
    testImplementation(kotlin("test"))
}
