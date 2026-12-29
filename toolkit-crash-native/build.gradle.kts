import ditto.gradle.playerNatives

plugins {
    `java-library`
    id("com.isycat.native")
}

/*
 * The native crash handler (C, src/native/crash.c) as the JVM loads it, through JNI, built for the host platform with the pinned Zig into a jar
 * of its own, which toolkit-crash loads from the class path where it is there. Apart from toolkit-crash so a
 * dedicated server, which ships no native code, still keeps breadcrumbs, reports its exceptions and gathers the JVM's
 * own crash files: only the in-process handler is left out.
 */

java.toolchain.languageVersion.set(JavaLanguageVersion.of(21))

/**
 * JNI's headers for every system: the JDK's jni.h, which is the same everywhere, and the toolkit's jni_md.h for the
 * declarations each system's JDK makes its own, so the handler builds for any system on any machine.
 */
val jniHeaders = javaToolchains.compilerFor { languageVersion.set(JavaLanguageVersion.of(21)) }.map { compiler ->
    listOf(compiler.metadata.installationPath.dir("include").file("jni.h"), layout.projectDirectory.file("src/native/jni/jni_md.h"))
}

val nativeLibrary by tasks.registering(ditto.gradle.ZigLibrary::class) {
    description = "Compiles the native crash handler for this platform with the pinned Zig."
    sources.from("src/native/crash.c")
    // Its own interface, which a native program calls (crash.h), and JNI's headers.
    includes.from(jniHeaders, "src/native/crash.h", "src/native/dump.h")
    library.set("toolkit-crash")
    resourcePath.set("toolkit/crash/native")
    // The JVM's build of it: JNI's entry points and the Java threads' stacks (a native program links crash.c without them).
    flags.set(listOf("-DTOOLKIT_CRASH_JNI", "-Wall", "-Wextra", "-Wno-unused-parameter", "-fno-omit-frame-pointer"))
    // Its own frames named in the reports it writes.
    debugSymbols.set(true)
    output.set(layout.buildDirectory.dir("native"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
}

/*
 * toolkit-dump (src/native/dump.c): writes a crash's minidump on Windows, as the crashed process cannot do so itself. Beside the
 * handler's library, which starts it, wherever that is put; built on every host.
 */
val dumpProgram by tasks.registering(ditto.gradle.ZigWindowsProgram::class) {
    description = "Compiles toolkit-dump, which writes a crash's minidump, for Windows with the pinned Zig."
    sources.from("src/native/dump.c")
    inputs.file("src/native/dump.h").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("header")
    program.set("toolkit-dump")
    resourcePath.set("toolkit/crash/native")
    flags.set(listOf("-DTOOLKIT_DUMP_PROGRAM", "-Wall", "-Wextra", "-Werror"))
    libraries.set(listOf("kernel32"))
    gui.set(false)
    output.set(layout.buildDirectory.dir("native-dump"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
}

sourceSets.main {
    resources.srcDir(nativeLibrary)
    resources.srcDir(dumpProgram)
}

// Every system's, for exports to other systems.
playerNatives(nativeLibrary)
artifacts.add(ditto.gradle.PLAYER_NATIVES, dumpProgram.flatMap { it.output })

// Every system's library in the published jar, as the same jar is taken on every system: this host's and those Zig
// makes for the others (playerNatives).
sourceSets.main {
    for (platform in ditto.gradle.PLAYER_PLATFORMS.filter { it != ditto.gradle.ZigToolchain.platform() }) {
        resources.srcDir(tasks.named(nativeLibrary.name + platform.split('-', '_').joinToString("") { it.replaceFirstChar(Char::uppercase) }))
    }
}
