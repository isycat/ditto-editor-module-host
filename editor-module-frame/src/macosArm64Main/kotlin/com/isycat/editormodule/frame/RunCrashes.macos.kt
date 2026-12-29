package com.isycat.editormodule.frame

import com.isycat.editormodule.LogWriter

/**
 * No crash reports on macOS yet: toolkit-crash's macOS library (a cinterop) builds only on a Mac, and the frame's macOS
 * library is built off one (by the Linux build, as every target's is), so the frame cannot take it there. The Linux and
 * Windows runs report theirs (RunCrashes.composeNative.kt).
 */
internal actual object RunCrashes {
    actual fun report(app: String, log: LogWriter?) {
        RunEnd.log = log
    }

    actual fun unseen(): NativeCrash? = null

    actual fun ends(failure: Throwable) {}

    actual fun failed(failure: Throwable) {
        println("the program failed as the system ended it: ${failure.stackTraceToString()}")
        RunEnd.failed(failure)
    }

    actual fun ended() = RunEnd.endedWell()

    actual fun alive() {}

    actual fun stalled(reason: String) = println("the program stopped answering: $reason")
}
