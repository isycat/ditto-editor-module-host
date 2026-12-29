plugins {
    `java-library`
    id("com.isycat.native")
}

/*
 * The single-file launcher for Windows (C, src/native/single.c) and Linux (src/native/single_posix.c), built with
 * the pinned Zig into a jar of its own, from which the tools write it out with an app directory carried after it: the app as
 * one program (toolkit.packaging.SingleFile). Windows' is built on every host, so a Windows app is written as one program on
 * any machine; Linux's on Linux. On macOS the app is its bundle, already one
 * item as Finder shows it, and its front (src/native/front_mac.c, below) shows the card as it starts.
 */

java.toolchain.languageVersion.set(JavaLanguageVersion.of(21))

// The programs' names in the jar: toolkit-single, toolkit-desktop. A program that packages them names its own copies.
val product = "toolkit"

/*
 * zstd's decoder (src/native/zstd, its sources as zstd 1.5.7 ships them, SOURCES.txt), which the single-file launchers
 * unpack the files the payload carries compressed with. Its portable C alone: no assembly, no older formats.
 */
val zstdSources = fileTree("src/native/zstd") { include("**/*.c") }
val zstdFlags = listOf("-DZSTD_DISABLE_ASM", "-DZSTD_LEGACY_SUPPORT=0")

/*
 * What writes a crash's minidump (toolkit-crash-native, dump.c), in the launcher too: a native program's library runs in the launcher's own
 * process, whose crash handler starts that program again to write it.
 */
val crashDump = rootProject.file("toolkit-crash-native/src/native/dump.c")
val crashDumpHeader = rootProject.file("toolkit-crash-native/src/native/dump.h")

val launcher by tasks.registering(ditto.gradle.ZigWindowsProgram::class) {
    description = "Compiles the single-file launcher for Windows with the pinned Zig."
    // Its manifest goes in as a resource, compiled by Zig from single.rc.
    sources.from("src/native/single.c", "src/native/single.rc", zstdSources, crashDump)
    inputs.file(crashDumpHeader).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("dump")
    inputs.file("src/native/single.manifest").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("manifest")
    inputs.file("src/native/java.h").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("java")
    inputs.file("src/native/desktop.h").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("desktop")
    inputs.dir("src/native/zstd").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("zstd")
    program.set("$product-single")
    resourcePath.set("toolkit/single/native")
    flags.set(listOf("-Wall", "-Wextra", "-Werror", "-DTOOLKIT_DUMP_EXPORTED") + zstdFlags)
    libraries.set(listOf("kernel32", "user32", "gdi32", "bcrypt"))
    gui.set(true)
    output.set(layout.buildDirectory.dir("native"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
}

/*
 * The same launcher as a console program, for an app's other launcher that is a command line (an app's `<name>-cli`):
 * a companion of the app's program, carrying no app of its own (src/native/single.c, "A companion"). Windows gives a
 * windowed program no console and opens one for a console program started from the desktop, so each is its own build.
 */
val consoleLauncher by tasks.registering(ditto.gradle.ZigWindowsProgram::class) {
    description = "Compiles the single-file launcher for Windows as a console program with the pinned Zig."
    sources.from("src/native/single.c", "src/native/single.rc", zstdSources, crashDump)
    inputs.file(crashDumpHeader).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("dump")
    inputs.file("src/native/single.manifest").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("manifest")
    inputs.file("src/native/java.h").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("java")
    inputs.file("src/native/desktop.h").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("desktop")
    inputs.dir("src/native/zstd").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("zstd")
    program.set("$product-single-console")
    resourcePath.set("toolkit/single/native")
    flags.set(listOf("-Wall", "-Wextra", "-Werror", "-DTOOLKIT_CONSOLE", "-DTOOLKIT_DUMP_EXPORTED") + zstdFlags)
    libraries.set(listOf("kernel32", "user32", "gdi32", "bcrypt"))
    gui.set(false)
    output.set(layout.buildDirectory.dir("native-console"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
}

/*
 * <product>-desktop (src/native/desktop.c): runs a program on a private desktop of its own, for what runs off the screen on
 * Windows with no launcher of its own to start it there: an app started on the person's desktop, which starts again there
 * (toolkit.ui.host.PrivateDesktop), and a build whose tasks open windows (docs/process.md). A console program, so what
 * it runs writes where its caller reads.
 */
val desktopProgram by tasks.registering(ditto.gradle.ZigWindowsProgram::class) {
    description = "Compiles $product-desktop, which runs a program on a private desktop, for Windows with the pinned Zig."
    sources.from("src/native/desktop.c")
    inputs.file("src/native/desktop.h").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("desktop")
    program.set("$product-desktop")
    resourcePath.set("toolkit/single/native")
    flags.set(listOf("-Wall", "-Wextra", "-Werror"))
    libraries.set(listOf("kernel32", "user32"))
    gui.set(false)
    output.set(layout.buildDirectory.dir("native-desktop"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
}

val linuxLauncher by tasks.registering(ditto.gradle.ZigLinuxProgram::class) {
    description = "Compiles the single-file launcher for Linux with the pinned Zig."
    sources.from("src/native/single_posix.c", zstdSources)
    inputs.file("src/native/utf8_posix.h").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("utf8")
    inputs.dir("src/native/zstd").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("zstd")
    program.set("$product-single")
    resourcePath.set("toolkit/single/native")
    flags.set(listOf("-Wall", "-Wextra", "-Werror") + zstdFlags)
    libraries.set(listOf("pthread", "dl"))
    output.set(layout.buildDirectory.dir("native-linux"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
    // Built on every host (the host's own on Linux, else x86-64), so a jar published from any host carries it.
    ditto.gradle.ZigToolchain.platform().let { host -> platform.set(if (host.startsWith("linux")) host else "linux-x86_64") }
}

/*
 * The launcher of a Linux app directory jpackage made (src/native/front_posix.c): bin/<name> in place of jpackage's, which
 * starts the JVM itself with a character set that writes every file name (ditto.gradle.Packaging's linuxFront puts it
 * in place, through toolkit-package's `linux-front`). In the jar, which the packaging tool runs with; built on every host,
 * the host's own on Linux, else the PC's.
 */
val linuxFront by tasks.registering(ditto.gradle.ZigLinuxProgram::class) {
    description = "Compiles the front launcher of Linux app directories with the pinned Zig."
    sources.from("src/native/front_posix.c")
    inputs.file("src/native/utf8_posix.h").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("utf8")
    program.set("$product-front")
    resourcePath.set("toolkit/single/native")
    flags.set(listOf("-Wall", "-Wextra", "-Werror"))
    libraries.set(listOf("dl"))
    output.set(layout.buildDirectory.dir("native-linux-front"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
    ditto.gradle.ZigToolchain.platform().let { host -> platform.set(if (host.startsWith("linux")) host else "linux-x86_64") }
}
/*
 * The front of a macOS app bundle (src/native/front_mac.c): Contents/MacOS/<name>, before jpackage's launcher, there as
 * <name>-splash and <name>-plain, so the app shows its opening card the moment it starts and shows none in a run that
 * shows nothing (toolkit.packaging.MacSplash puts it in place). In the jar for the tools; built on every host, the host's
 * own on a Mac, else Apple silicon's, so every host checks that it compiles.
 */
val macFront by tasks.registering(ditto.gradle.ZigMacProgram::class) {
    description = "Compiles the front launcher of macOS app bundles with the pinned Zig."
    sources.from("src/native/front_mac.c")
    program.set("$product-front")
    resourcePath.set("toolkit/single/native")
    flags.set(listOf("-Wall", "-Wextra", "-Werror"))
    output.set(layout.buildDirectory.dir("native-mac-front"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
    ditto.gradle.ZigToolchain.platform().let { host -> platform.set(if (host.startsWith("macos")) host else "macos-aarch64") }
}

/*
 * toolkit-keeper (src/native/keeper_posix.c): ends a program's processes once it has ended, however it ended, on Linux and
 * macOS, where no job object does (toolkit.shell.OwnProcesses starts it). Built on every host, the host's own on Linux and
 * on a Mac, else x86-64 Linux's and Apple silicon's.
 */
val linuxKeeper by tasks.registering(ditto.gradle.ZigLinuxProgram::class) {
    description = "Compiles toolkit-keeper for Linux with the pinned Zig."
    sources.from("src/native/keeper_posix.c")
    program.set("$product-keeper")
    resourcePath.set("toolkit/single/native")
    flags.set(listOf("-Wall", "-Wextra", "-Werror"))
    libraries.set(emptyList())
    output.set(layout.buildDirectory.dir("native-linux-keeper"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
    ditto.gradle.ZigToolchain.platform().let { host -> platform.set(if (host.startsWith("linux")) host else "linux-x86_64") }
}
val macKeeper by tasks.registering(ditto.gradle.ZigMacProgram::class) {
    description = "Compiles toolkit-keeper for macOS with the pinned Zig."
    sources.from("src/native/keeper_posix.c")
    program.set("$product-keeper")
    resourcePath.set("toolkit/single/native")
    flags.set(listOf("-Wall", "-Wextra", "-Werror"))
    output.set(layout.buildDirectory.dir("native-mac-keeper"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
    ditto.gradle.ZigToolchain.platform().let { host -> platform.set(if (host.startsWith("macos")) host else "macos-aarch64") }
}

/*
 * Windows COM IThumbnailProvider DLL (src/native/thumbnailer_win.c): per-user (HKCU) shell thumbnail handler for ditto
 * apps, built on every host with the pinned Zig.
 */
val windowsThumbnailer by tasks.registering(ditto.gradle.ZigLibrary::class) {
    description = "Compiles the Windows COM IThumbnailProvider DLL with the pinned Zig."
    sources.from("src/native/thumbnailer_win.c", "src/native/thumbnailer_win.def")
    library.set("$product-thumbnailer")
    resourcePath.set("toolkit/single/native")
    platform.set("windows-x86_64")
    flags.set(listOf("-Wall", "-Wextra", "-Werror", "-lole32", "-loleaut32", "-lwindowscodecs", "-lgdi32", "-ladvapi32", "-lbcrypt", "-lshlwapi", "-lkernel32"))
    output.set(layout.buildDirectory.dir("native-windows-thumbnailer"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
}

/*
 * Linux freedesktop thumbnailer helper (src/native/thumbnailer_posix.c): fast embedded/cache PNG extractor with
 * `--thumbnail` fallback, built on every host with the pinned Zig.
 */
val linuxThumbnailer by tasks.registering(ditto.gradle.ZigLinuxProgram::class) {
    description = "Compiles the Linux freedesktop thumbnailer helper with the pinned Zig."
    sources.from("src/native/thumbnailer_posix.c")
    program.set("$product-thumbnailer")
    resourcePath.set("toolkit/single/native")
    flags.set(listOf("-Wall", "-Wextra", "-Werror"))
    libraries.set(emptyList())
    output.set(layout.buildDirectory.dir("native-linux-thumbnailer"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
    ditto.gradle.ZigToolchain.platform().let { host -> platform.set(if (host.startsWith("linux")) host else "linux-x86_64") }
}

/* macOS Quick Look QLThumbnailProvider Objective-C source bundled in the jar so macOS packaging compiles the .appex. */
val macThumbnailerSource by tasks.registering(Copy::class) {
    from("src/native/thumbnailer_mac.m") {
        into("toolkit/single/native/macos")
    }
    into(layout.buildDirectory.dir("native-mac-thumbnailer"))
}

/** The programs an app exported for another system carries for its own tools: Windows' launcher and Linux's front. */
val playerNatives by configurations.creating {
    isCanBeConsumed = true
    isCanBeResolved = false
}
artifacts.add(playerNatives.name, launcher.flatMap { it.output })
artifacts.add(playerNatives.name, linuxFront.flatMap { it.output })

sourceSets.main {
    resources.srcDir(launcher)
    resources.srcDir(consoleLauncher)
    resources.srcDir(desktopProgram)
    resources.srcDir(linuxLauncher)
    resources.srcDir(linuxFront)
    resources.srcDir(macFront)
    resources.srcDir(linuxKeeper)
    resources.srcDir(macKeeper)
    resources.srcDir(windowsThumbnailer)
    resources.srcDir(linuxThumbnailer)
    resources.srcDir(macThumbnailerSource)
}
