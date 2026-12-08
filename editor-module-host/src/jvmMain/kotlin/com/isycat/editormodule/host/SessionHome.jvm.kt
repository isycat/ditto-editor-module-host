package com.isycat.editormodule.host

import com.isycat.editormodule.LogFile
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.files.path

actual fun sessionHome(directory: FilePath, program: String): SessionHome = SessionHome(
    Preferences(directory.path.resolve("preferences")),
    HostRecovery(directory.path.resolve("recovery")),
    // This run's log beside the last runs'.
    LogFile(directory.path.resolve("logs"), program),
)
