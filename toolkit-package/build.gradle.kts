// Packaging a program on the toolkit as it ships: the app directory jpackage made as one program that unpacks beside
// itself (SingleFile, with toolkit-single-native's launchers), a Mac bundle that shows its card as it starts (MacSplash).
// Programs' builds run it through the build logic's packaging (ditto.gradle.singleFileTask).
plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // The apps directory the program's own files go in (toolkit.files.Install).
    implementation(project(":toolkit-files"))
    // The keys the updater knows, which a release is signed with one of (ReleaseKeys).
    implementation(project(":toolkit-updates"))
    // zstd, which the files the payload carries compressed are compressed with (the launchers carry its decoder).
    implementation(libs.zstd.jni)
    // The single-file launchers and the Mac's front, which it writes the program from.
    runtimeOnly(project(":toolkit-single-native"))
    testImplementation(kotlin("test"))
}
