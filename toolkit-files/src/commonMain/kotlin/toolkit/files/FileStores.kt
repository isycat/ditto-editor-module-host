package toolkit.files

/** This platform's own files: the computer's on the desktop ([SystemFileStore]), the origin's private files in a browser. */
expect val systemFiles: FileStore

/** [this] as the person reads it on this platform: in the system's own separators on the desktop (`C:\w\a.note`). */
expect val FilePath.shown: String

/** What this platform's paths are shown with between names: the system's on the desktop, `/` in a browser. */
expect val shownSeparator: String
