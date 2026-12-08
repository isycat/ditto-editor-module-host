package com.isycat.editormodule.host

import com.isycat.editormodule.LogFile
import kotlinx.coroutines.CoroutineScope
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.files.systemFiles

actual fun sessionHome(directory: FilePath, program: String, scope: CoroutineScope): SessionHome = SessionHome(
    Preferences(directory.resolve("preferences")),
    HostRecovery(directory.resolve("recovery")),
    // This run's log beside the last runs', as on the JVM.
    LogFile(directory.resolve("logs"), program, systemRuns.own, systemFiles, scope),
)
