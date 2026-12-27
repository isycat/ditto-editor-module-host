@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.cinterop.toKString
import kotlinx.coroutines.awaitCancellation
import platform.posix.SIGTERM
import platform.posix.getpid
import platform.posix.kill
import platform.posix.realpath
import platform.posix.setenv
import platform.posix.usleep
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.shell.ChildProcess

internal actual val ASKS = false
internal actual val ENDS_UNHEARD = true
internal actual val SIGNALS = true
internal actual val REPORTS = true

internal actual fun testProgram(): String = checkNotNull(realpath("/proc/self/exe", null)).toKString()

internal actual fun endSession(child: ChildProcess, directory: FilePath) = terminate(child)

internal actual fun terminate(child: ChildProcess) {
    kill(child.id.toInt(), SIGTERM)
}

internal actual suspend fun whileWaiting(directory: FilePath): Unit = awaitCancellation()

/** The X server goes before anything told the program that its session ends ([OwnWindow.onSystemEnd]). */
class DisplayLostTest {
    @Test
    fun theProgramStillWritesItsStateAsTheXServerGoes() {
        val directory = Disk.temporaryDirectory("display-lost")
        val number = 1000 + getpid() % 30000
        val server = ChildProcess.start(listOf("Xvfb", ":$number", "-screen", "0", "800x600x24", "-nolisten", "tcp")) ?: return println("skipped: no Xvfb here")
        val before = platform.posix.getenv("DISPLAY")?.toKString()
        val socket = FilePath.of("/tmp/.X11-unix/X$number")
        var child: TestChild? = null
        fun waitFor(what: String, ready: () -> Boolean) {
            repeat(2000) {
                if (ready()) return
                usleep(20_000u)
            }
            error("no $what in 40 s; it said ${child?.output()}")
        }
        try {
            waitFor("X server") { exists(socket) }
            setenv("DISPLAY", ":$number", 1)
            child = TestChild("works", directory)
            waitFor("window") { exists(directory.resolve("ready")) }
            server.end()
            waitFor("end of the program") { child.ended() != null }
            assertEquals(0, child.ended())
            assertEquals("1", Disk.read(directory.resolve("worked")).decodeToString())
            assertEquals("400x300", Disk.read(directory.resolve("place")).decodeToString(), "where its window last stood")
            assertFalse(exists(directory.resolve("crashes/running")), "its run counts as ended well")
            val said = child.output()
            assertTrue("the connection to the X server broke" in said, "it says why it ended: $said")
        } finally {
            if (before != null) setenv("DISPLAY", before, 1)
            child?.kill()
            server.end()
            server.waitFor()
            server.close()
            for (name in listOf("ready", "worked", "place")) if (exists(directory.resolve(name))) Disk.delete(directory.resolve(name))
            if (Disk.entries(directory).isEmpty()) Disk.delete(directory)
        }
    }
}
