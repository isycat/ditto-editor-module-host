package com.isycat.editormodule.host

import toolkit.files.FilePath
import toolkit.files.Preferences

// A page keeps the person's choices in the origin's storage and the unsaved work in the origin's files, each tab its
// own run ([systemRuns]); the log comes with its store in the origin's files (frames step 5, docs/frames.md).
actual fun sessionHome(directory: FilePath, program: String): SessionHome =
    SessionHome(Preferences.shared(), HostRecovery(directory.resolve(program).resolve("recovery")), null)
