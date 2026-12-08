package com.isycat.editormodule.host

import com.isycat.editormodule.LogFile
import kotlinx.coroutines.CoroutineScope
import toolkit.files.BrowserFileStore
import toolkit.files.FilePath
import toolkit.files.Preferences

// A page keeps the person's choices in the origin's storage, and the unsaved work and the log in the origin's files,
// each tab its own run ([systemRuns]).
actual fun sessionHome(directory: FilePath, program: String, scope: CoroutineScope): SessionHome {
    val home = directory.resolve(program)
    return SessionHome(
        Preferences.shared(),
        HostRecovery(home.resolve("recovery")),
        LogFile(home.resolve("logs"), program, systemRuns.own, BrowserFileStore, scope),
    )
}
