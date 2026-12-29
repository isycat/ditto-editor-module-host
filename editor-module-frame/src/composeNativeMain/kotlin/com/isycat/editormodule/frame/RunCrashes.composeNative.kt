package com.isycat.editormodule.frame

import com.isycat.editormodule.Log
import com.isycat.editormodule.LogFile
import com.isycat.editormodule.LogWriter
import toolkit.crash.Crashes
import toolkit.files.shown
import toolkit.ui.CrashShown

internal actual object RunCrashes {
    actual fun report(app: String, log: LogWriter?) {
        RunEnd.log = log
        if (!Crashes.install(app)) return
        (log as? LogFile)?.let { Crashes.tell(it.file) }
        for (report in Crashes.gathered()) log?.write(Log.Level.WARNING, "an earlier run ended badly: its report is ${report.resolve("report.txt").text}")
    }

    actual fun unseen(): NativeCrash? {
        val reports = Crashes.unseen()
        val newest = reports.firstOrNull() ?: return null
        val report = Crashes.text(newest)
        fun said(field: String) = report.lineSequence().firstOrNull { it.startsWith(field) }?.removePrefix(field)
        return NativeCrash(
            CrashShown(
                time = said("time: ").orEmpty().substringBefore(" ("),
                summary = said("What happened: ") ?: said("Crash report: ") ?: "no report was written",
                directory = newest.shown,
                others = reports.size - 1,
            ),
            files = { mapOf("report.txt" to report) },
            seen = { reports.forEach(Crashes::markSeen) },
        )
    }

    actual fun ends(failure: Throwable) = Crashes.ends(failure)

    actual fun failed(failure: Throwable) {
        Crashes.exception(failure, ends = true)
        RunEnd.failed(failure)
    }

    actual fun ended() {
        RunEnd.endedWell()
        Crashes.ended()
    }

    actual fun alive() = Crashes.context.alive()

    actual fun stalled(reason: String) {
        val log = RunEnd.log
        log?.write(Log.Level.WARNING, "the program stopped answering: $reason")
        val kept = Crashes.report("the program stopped answering: $reason", "stall") ?: return
        log?.write(Log.Level.WARNING, "every thread's stack is in ${kept.text}")
    }
}
