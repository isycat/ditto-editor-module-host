@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import com.isycat.editormodule.frame.end.toolkit_end_by
import com.isycat.editormodule.frame.end.toolkit_end_leave
import com.isycat.editormodule.frame.end.toolkit_end_listen
import com.isycat.editormodule.frame.end.toolkit_end_now
import com.isycat.editormodule.frame.end.toolkit_end_wait
import com.isycat.editormodule.frame.end.toolkit_end_with_display
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.staticCFunction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.posix.pthread_equal
import platform.posix.pthread_self
import platform.posix.pthread_t
import platform.posix.sleep

/**
 * Linux's: a session that ends sends its programs SIGTERM (systemd, a session manager, the launcher passing it on), and
 * its X server may go before that comes, which Xlib tells by its handler for a broken connection. Nothing asks first.
 */
internal object LinuxSystemEnd {
    private var end: SystemEnd? = null
    private var quit: () -> Unit = {}
    private var main: pthread_t = 0uL
    private var waiting = false

    /** Whether the X server is gone: nothing may be asked of it any more, as Xlib would end the process at that. */
    @Volatile
    var displayLost = false
        private set

    /** From here on [end] is told, on this, the main thread; [quit] then closes the window. */
    fun listen(end: SystemEnd, quit: () -> Unit) {
        this.end = end
        this.quit = quit
        main = pthread_self()
        toolkit_end_with_display(staticCFunction(::connectionLost))
        if (toolkit_end_listen() == 0 || waiting) return
        waiting = true
        // One thread for as long as the process runs.
        CoroutineScope(Dispatchers.IO).launch {
            while (true) heard(toolkit_end_wait().takeIf { it != 0 } ?: return@launch)
        }
    }

    /** The window closed: the signals end the process at once again. */
    fun leave() {
        toolkit_end_leave()
        end = null
        quit = {}
    }

    /** [signal] came: the program ends on its main thread, or at once by the signal where that hangs. */
    private suspend fun heard(signal: Int) {
        val taken = Taken()
        CoroutineScope(NativeDesktop.mainThread).launch {
            taken.up = true
            val end = end ?: return@launch
            end.now()
            quit()
        }
        val asked = TimeSource.Monotonic.markNow()
        while (!taken.up) {
            if (asked.elapsedNow() > HUNG) return toolkit_end_by(signal)
            delay(20)
        }
    }

    private class Taken {
        @Volatile
        var up = false
    }

    /** As Xlib found a connection broken. Never returns on the main thread. */
    fun lost() {
        displayLost = true
        if (pthread_equal(pthread_self(), main) == 0) {
            // The main thread finds its own broken too, and ends the program meanwhile.
            sleep(HUNG.inWholeSeconds.toUInt())
            return
        }
        end?.now()
        // Else nothing tells this end from a window the person closed. After the program's work, as its output may be gone too.
        println("the connection to the X server broke: the program ended")
        toolkit_end_now()
    }

    /** How long the main thread may take to hear of its end. */
    private val HUNG = 10.seconds
}

@Suppress("UNUSED_PARAMETER")
private fun connectionLost(display: COpaquePointer?): Int {
    LinuxSystemEnd.lost()
    return 0
}
