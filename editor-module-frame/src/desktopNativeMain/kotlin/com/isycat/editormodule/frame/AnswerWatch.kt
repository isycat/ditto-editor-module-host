package com.isycat.editormodule.frame

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * Watches that a native program's window answers the system: asked every [every], it is [stalled] once it has not answered
 * [MISSED] times in a row, some 10 seconds, told as it happens, as the main thread may never come back to say so itself.
 * [answers] waits a second at most, so a machine that slept meanwhile counts as one time, not as many. The JVM's interface
 * has its own watch, of its frames (toolkit.ui.host.FrameWatch).
 */
internal class AnswerWatch(
    private val answers: suspend () -> Boolean,
    /** Told each time it answers: the program is alive then ([toolkit.crash.CrashContext.alive]). */
    private val alive: () -> Unit,
    private val stalled: (reason: String) -> Unit,
    private val every: Duration = 5.seconds,
) {
    private var told = 0

    /** Watches for as long as its coroutine runs; never on the main thread. */
    suspend fun run(): Nothing {
        while (true) {
            var missed = 0
            while (!answers()) if (++missed == MISSED && told++ < MOST) stalled("its window has not answered for $MISSED seconds")
            alive()
            delay(every)
        }
    }

    companion object {
        const val MISSED = 10

        /** How many a run tells of, as a machine at full load may hold it up again and again. */
        const val MOST = 3
    }
}
