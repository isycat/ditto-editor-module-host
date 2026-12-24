package com.isycat.editormodule.frame

import com.isycat.editormodule.Log
import com.isycat.editormodule.LogFile
import com.isycat.editormodule.LogWriter
import toolkit.crash.Crashes
import toolkit.ui.CrashShown

internal actual object RunCrashes {
    actual fun report(app: String, log: LogWriter?) {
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
                directory = newest.text,
                others = reports.size - 1,
            ),
            files = { mapOf("report.txt" to report) },
            seen = { reports.forEach(Crashes::markSeen) },
        )
    }

    actual fun failed(failure: Throwable) = Crashes.exception(failure, ends = true)

    actual fun ended() = Crashes.ended()
}
