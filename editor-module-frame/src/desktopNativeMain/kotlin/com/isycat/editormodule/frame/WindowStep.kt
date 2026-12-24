package com.isycat.editormodule.frame

import kotlin.time.Duration
import kotlin.time.TimeSource

/**
 * One step of a window's becoming another ([NextWindow.become]): [name] says what was done by [at], counted from the
 * call. For a program's log: the steps and their names are what the window does today, and may change with it.
 */
class WindowStep internal constructor(val name: String, val at: Duration) {
    override fun toString() = "$name ${at.inWholeMicroseconds / 1000.0} ms"
}

/** The steps of one window's becoming another, noted as they are done, on the main thread. */
internal class WindowSteps(private val report: (List<WindowStep>) -> Unit) {
    private val asked = TimeSource.Monotonic.markNow()
    private val steps = ArrayList<WindowStep>()

    fun done(name: String) {
        steps += WindowStep(name, asked.elapsedNow())
    }

    fun report() = report(steps)
}
