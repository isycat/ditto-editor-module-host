package com.isycat.editormodule.host

import toolkit.files.FilePath
import toolkit.files.Preferences

// A page keeps the person's choices in the origin's storage, whatever directory is named; the kept work and the log come
// with their stores in the origin's files (frames step 5, docs/frames.md).
actual fun sessionHome(directory: FilePath, program: String): SessionHome = SessionHome(Preferences.shared(), null, null)
