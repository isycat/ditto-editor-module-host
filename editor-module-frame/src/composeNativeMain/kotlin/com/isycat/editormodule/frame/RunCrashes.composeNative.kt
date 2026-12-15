package com.isycat.editormodule.frame

import com.isycat.editormodule.Log
import com.isycat.editormodule.LogFile
import com.isycat.editormodule.LogWriter
import toolkit.crash.Crashes

internal actual object RunCrashes {
    actual fun report(app: String, log: LogWriter?) {
        if (!Crashes.install(app)) return
        (log as? LogFile)?.let { Crashes.tell(it.file) }
        for (report in Crashes.gathered()) log?.write(Log.Level.WARNING, "an earlier run ended badly: its report is ${report.resolve("report.txt").text}")
    }

    actual fun ended() = Crashes.ended()
}
