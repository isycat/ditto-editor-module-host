package com.isycat.editormodule.frame

import com.isycat.editormodule.Log
import com.isycat.editormodule.host.EditorProgram
import toolkit.crash.Crashes
import java.util.concurrent.atomic.AtomicInteger

/**
 * Catches what goes wrong in [program] from now on ([toolkit.crash.Crashes]): whatever ends it is kept in a report in its
 * product's directory, which its next start shows in its main window ([HostWindows]), to submit to dittoSPACE; an
 * exception no one caught that it lives on after is kept there as a record, the first [KEPT] of a run, and handled as it
 * was before. What earlier runs left is said in [log]. [runEditor] calls it; a program with a `main` of its own calls it
 * first thing, and [Crashes.ended] once it has closed. One that installed crash reports itself keeps its own.
 */
fun catchCrashes(program: EditorProgram, log: Log? = null) {
    Crashes.install(program.id)
    for (report in Crashes.gathered()) log?.warning("an earlier run ended badly: its report is in ${report.dir}")
    val before = Thread.getDefaultUncaughtExceptionHandler()
    val kept = AtomicInteger()
    Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
        if (kept.incrementAndGet() <= KEPT) Crashes.exception(thread, failure, ends = false)
        if (before != null) before.uncaughtException(thread, failure)
        else {
            System.err.print("Exception in thread \"${thread.name}\" ")
            failure.printStackTrace()
        }
    }
}

/** How many exceptions no one caught a run keeps: one thrown at every frame would fill the disk. */
private const val KEPT = 5
