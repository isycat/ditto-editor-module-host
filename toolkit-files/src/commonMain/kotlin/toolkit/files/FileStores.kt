package toolkit.files

/** This platform's own files: the computer's on the desktop ([SystemFileStore]), the origin's private files in a browser. */
expect val systemFiles: FileStore

/** [this] as the person reads it on this platform: in the system's own separators on the desktop (`C:\w\a.note`). */
expect val FilePath.shown: String

/** What this platform's paths are shown with between names: the system's on the desktop, `/` in a browser. */
expect val shownSeparator: String

/**
 * The directory the running program's own executable is in (on Windows, its library's, where a single-file launcher runs
 * the program as a library in its own process), where a native program reads the files it ships beside itself (its
 * fonts, grammars and themes). A library the program loads, as a plugin, is answered the program's too; null where it has no executable of its own or the system does not say: a JVM
 * program reads them from its class path, a browser page from its origin.
 */
expect fun programDirectory(): FilePath?
