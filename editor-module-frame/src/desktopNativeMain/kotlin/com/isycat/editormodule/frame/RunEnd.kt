package com.isycat.editormodule.frame

import com.isycat.editormodule.Log
import com.isycat.editormodule.LogWriter
import kotlin.concurrent.Volatile

/** What a native run's log says of its end: who asked for it, and that it ended well. A log without that last line is one of a run that did not. */
internal object RunEnd {
    /** The run's log, from [RunCrashes.report] on; null where it keeps none. */
    @Volatile
    var log: LogWriter? = null

    /** Someone asks the program to end, or its window to close; it may still stay, as where the person is asked about unsaved work. */
    fun asked(who: String) = say(who)

    fun endedWell() {
        say("the program ended well")
        // Said once: a window's close and the program's own call may both say so.
        log = null
    }

    /** What the program did as it ended failed: its report says so, and the log no good end. */
    fun failed(failure: Throwable) {
        log?.write(Log.Level.ERROR, "the program failed as it ended", failure.stackTraceToString())
        log = null
    }

    private fun say(line: String) {
        log?.write(Log.Level.INFO, line)
    }

    /** The system tells a program's window to close alike whoever wants it: the person by its button, its keys or the taskbar, or another program. */
    const val WINDOW = "the window was asked to close, by the person or another program"
    const val PROGRAM = "the program closes its window"
    const val SYSTEM = "the system ends the program"
}
