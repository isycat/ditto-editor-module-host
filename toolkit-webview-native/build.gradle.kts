plugins {
    `java-library`
    id("com.isycat.native")
}

/*
 * toolkit-web (C, src/native), the program a page is drawn in by the system's own web engine (docs/webview.md): one for
 * each system, built with the pinned Zig on every host into a jar of its own, which a JVM program writes it out of and a
 * native program's packaging puts it beside the program from. No system's web engine is needed to build it, nor shipped.
 */

java.toolchain.languageVersion.set(JavaLanguageVersion.of(21))

val native = "toolkit/web/native"
val warnings = listOf("-Wall", "-Wextra", "-Werror", "-Wno-c23-extensions")

/** Every system's: web.c, with what it includes. */
fun DefaultTask.shared() {
    inputs.file("src/native/web.h").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("messages")
    inputs.file("src/native/page.js").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("page")
}

val webView2 by tasks.registering(ditto.gradle.WebView2Sdk::class) {
    description = "Takes the header and the loader of the pinned WebView2 SDK."
    resourcePath.set(native)
    headers.set(layout.buildDirectory.dir("webview2/include"))
    output.set(layout.buildDirectory.dir("webview2/native"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
}

val windowsProgram by tasks.registering(ditto.gradle.ZigWindowsProgram::class) {
    description = "Compiles toolkit-web for Windows with the pinned Zig."
    sources.from("src/native/web.c", "src/native/engine_windows.c")
    includes.from("src/native/webview2", webView2.flatMap { it.headers })
    shared()
    program.set("toolkit-web")
    resourcePath.set(native)
    flags.set(warnings)
    libraries.set(listOf("ole32", "oleaut32", "user32", "d3d11", "dxgi", "shlwapi", "coremessaging", "api-ms-win-core-winrt-l1-1-0", "api-ms-win-core-winrt-string-l1-1-0"))
    // No console of its own: it is started by a program with none.
    gui.set(true)
    output.set(layout.buildDirectory.dir("native-windows"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
}

// Linux's and macOS's on every host, the host's own there, else x86-64 Linux's and Apple silicon's.
val linuxProgram by tasks.registering(ditto.gradle.ZigLinuxProgram::class) {
    description = "Compiles toolkit-web for Linux with the pinned Zig."
    sources.from("src/native/web.c", "src/native/engine_linux.c")
    shared()
    program.set("toolkit-web")
    resourcePath.set(native)
    flags.set(warnings)
    libraries.set(listOf("m", "pthread", "dl"))
    output.set(layout.buildDirectory.dir("native-linux"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
    ditto.gradle.ZigToolchain.platform().let { host -> platform.set(if (host.startsWith("linux")) host else "linux-x86_64") }
}

val macProgram by tasks.registering(ditto.gradle.ZigMacProgram::class) {
    description = "Compiles toolkit-web for macOS with the pinned Zig."
    sources.from("src/native/web.c", "src/native/engine_mac.c")
    shared()
    program.set("toolkit-web")
    resourcePath.set(native)
    flags.set(warnings)
    output.set(layout.buildDirectory.dir("native-mac"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
    ditto.gradle.ZigToolchain.platform().let { host -> platform.set(if (host.startsWith("macos")) host else "macos-aarch64") }
}

sourceSets.main {
    resources.srcDir(webView2.flatMap { it.output })
    resources.srcDir(windowsProgram)
    resources.srcDir(linuxProgram)
    resources.srcDir(macProgram)
}
