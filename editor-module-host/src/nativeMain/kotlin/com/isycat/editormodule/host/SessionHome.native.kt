package com.isycat.editormodule.host

import toolkit.files.FilePath
import toolkit.files.Preferences

// The person's choices; the kept work and the log come with their native stores (frames step 5, docs/frames.md).
actual fun sessionHome(directory: FilePath, program: String): SessionHome =
    SessionHome(Preferences(directory.resolve("preferences")), null, null)
