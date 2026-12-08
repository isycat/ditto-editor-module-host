package com.isycat.editormodule.host

import toolkit.files.FilePath
import toolkit.files.Preferences

// The person's choices and the unsaved work; the log comes with its native store (frames step 5, docs/frames.md).
actual fun sessionHome(directory: FilePath, program: String): SessionHome =
    SessionHome(Preferences(directory.resolve("preferences")), HostRecovery(directory.resolve("recovery")), null)
