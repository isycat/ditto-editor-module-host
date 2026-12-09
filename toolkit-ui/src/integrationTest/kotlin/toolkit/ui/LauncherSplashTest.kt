package toolkit.ui

import java.io.File
import java.io.BufferedReader
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.absolutePathString
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A single-file app's launcher splash (toolkit-single-native, toolkit.shell.LauncherSplash) goes once the app's card has
 * taken its place, and stays until then, with real windows: an app written as one program with its splash, started as
 * the person starts it. The app is a JVM started straight by the app directory's launcher, with no jpackage launcher
 * between: the app claims the launch over the launcher's claim, whatever processes stand between them, and a program
 * it starts in turn, which inherits the claim's name, cannot claim it.
 */
class LauncherSplashTest {
    private val scratch: Path = Files.createTempDirectory("toolkit-splash")
    private val os = System.getProperty("os.name")
    private val windows = os.startsWith("Windows")

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    @Test
    fun theSplashGoesOnceTheAppsCardHasItsPlaceAndNotBefore() {
        if (!windows && !(os.startsWith("Linux") && !System.getenv("DISPLAY").isNullOrEmpty())) return
        val program = singleProgram()
        // On Windows the class path and main class are the app directory's .cfg's, as jpackage writes them.
        val app = ProcessBuilder(if (windows) listOf(program.absolutePathString()) else listOf(program.absolutePathString(), "-cp", System.getProperty("java.class.path"), SplashProbe::class.java.name))
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        try {
            val said = app.inputStream.bufferedReader()
            val tell = app.outputStream.bufferedWriter()
            assertEquals("claimed true", said.line(), "the app claims its launch")
            val splash = said.line().removePrefix("splash ").toLong()
            assertTrue(splash != 0L && Windows.shows(splash), "the splash shows as the app starts")
            assertEquals("child claimed false", said.line(), "a program the app starts cannot claim its launch")
            // Claimed and waited on, with no card yet: it stays.
            Thread.sleep(1_000)
            assertTrue(Windows.shows(splash), "the splash goes before the app's card has its place")
            tell.write("card\n")
            tell.flush()
            assertEquals("card shown", said.line())
            val gone = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (Windows.shows(splash) && System.nanoTime() < gone) Thread.sleep(20)
            assertTrue(!Windows.shows(splash), "the splash is still up once the app's card has its place")
            assertTrue(app.isAlive, "the app ended: the splash went with it, not with its card")
            tell.write("end\n")
            tell.flush()
            assertTrue(app.waitFor(30, TimeUnit.SECONDS), "the app did not end")
        } finally {
            app.destroyForcibly()
        }
    }

    private fun BufferedReader.line(): String = readLine() ?: error("the app ended before it said what was expected")

    /**
     * The probe app written as one program with its splash: its directory jpackage's layout with a Java runtime of its own (Windows,
     * whose launcher is a program) or a script that runs this test's Java (Linux), started with the probe's class path.
     */
    private fun singleProgram(): Path {
        val splash = scratch.resolve("splash")
        OpeningCard.writeSplash(splash, "probe", null, "Starting", OpeningCard.mark(java.awt.Color(0x90, 0x85, 0xE9)), emptyList(), "--off-screen")
        val directory = scratch.resolve("app")
        val java = Path.of(System.getProperty("java.home"))
        val launcher = if (windows) {
            // jpackage's layout: the launcher, app/<launcher>.cfg and runtime/, a Java runtime of the app's own.
            val runtime = directory.resolve("runtime")
            val jlink = java.resolve("bin/jlink.exe")
            val made = ProcessBuilder(jlink.toString(), "--add-modules", "ALL-MODULE-PATH", "--output", runtime.toString(), "--no-header-files", "--no-man-pages")
                .inheritIO().start()
            check(made.waitFor(5, TimeUnit.MINUTES) && made.exitValue() == 0) { "jlink failed" }
            Files.copy(runtime.resolve("bin/java.exe"), directory.resolve("probe.exe"))
            Files.createDirectories(directory.resolve("app"))
            val classPath = System.getProperty("java.class.path").split(File.pathSeparatorChar).joinToString("") { "app.classpath=${it.replace('\\', '/')}\n" }
            Files.writeString(directory.resolve("app/probe.cfg"), "[Application]\n${classPath}app.mainclass=${SplashProbe::class.java.name}\n")
            "probe.exe"
        } else {
            Files.createDirectories(directory.resolve("bin"))
            val script = directory.resolve("bin/probe")
            Files.writeString(script, "#!/bin/sh\nexec '${java.resolve("bin/java")}' \"$@\"\n")
            script.toFile().setExecutable(true)
            "bin/probe"
        }
        val out = scratch.resolve(if (windows) "probe.exe" else "probe")
        toolkit.packaging.SingleFile.write(directory, launcher, out, "probe", splash)
        return out
    }

    /** Whether a splash window shows: Windows' or X11's. */
    private object Windows {
        fun shows(handle: Long): Boolean =
            if (System.getProperty("os.name").startsWith("Windows")) {
                val window = com.sun.jna.platform.win32.WinDef.HWND(com.sun.jna.Pointer(handle))
                com.sun.jna.platform.win32.User32.INSTANCE.IsWindow(window) && com.sun.jna.platform.win32.User32.INSTANCE.IsWindowVisible(window)
            } else x11Shows(handle)

        private fun x11Shows(handle: Long): Boolean {
            val x11 = com.sun.jna.platform.unix.X11.INSTANCE
            val display = x11.XOpenDisplay(null) ?: error("no X display")
            try {
                val root = com.sun.jna.platform.unix.X11.WindowByReference()
                val parent = com.sun.jna.platform.unix.X11.WindowByReference()
                val children = com.sun.jna.ptr.PointerByReference()
                val count = com.sun.jna.ptr.IntByReference()
                x11.XQueryTree(display, x11.XDefaultRootWindow(display), root, parent, children, count)
                val listed = children.value?.getLongArray(0, count.value) ?: LongArray(0)
                children.value?.let { x11.XFree(it) }
                if (handle !in listed) return false
                val attributes = com.sun.jna.platform.unix.X11.XWindowAttributes()
                x11.XGetWindowAttributes(display, com.sun.jna.platform.unix.X11.Window(handle), attributes)
                return attributes.map_state == com.sun.jna.platform.unix.X11.IsViewable
            } finally {
                x11.XCloseDisplay(display)
            }
        }
    }
}

/**
 * The app [LauncherSplashTest] starts as one program: says whether it claimed its launch and which splash shows, starts
 * a program of its own that tries to claim it too, then shows its card when told, and ends when told.
 */
object SplashProbe {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.firstOrNull() == "child") {
            println("child claimed ${toolkit.shell.LauncherSplash.launched != null}")
            return
        }
        println("claimed ${toolkit.shell.LauncherSplash.launched != null}")
        println("splash ${System.getenv("TOOLKIT_SPLASH")?.substringBefore(' ') ?: 0}")
        val runtime = Path.of(System.getProperty("java.home"), "bin", if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java")
        val child = ProcessBuilder(runtime.toString(), "-cp", System.getProperty("java.class.path"), SplashProbe::class.java.name, "child").redirectError(ProcessBuilder.Redirect.INHERIT).start()
        println(child.inputStream.bufferedReader().readText().trim())
        child.waitFor()
        val told = System.`in`.bufferedReader()
        check(told.readLine() == "card")
        val card = OpeningCard.show("probe", null, listOf("Starting"), null, OpeningCard.mark(java.awt.Color(0x90, 0x85, 0xE9)))
        println("card shown")
        told.readLine()
        card.close()
        kotlin.system.exitProcess(0)
    }
}
