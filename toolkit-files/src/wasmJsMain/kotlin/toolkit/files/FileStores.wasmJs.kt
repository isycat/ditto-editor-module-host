package toolkit.files

actual val systemFiles: FileStore get() = BrowserFileStore

actual val FilePath.shown: String get() = text

actual val shownSeparator: String = "/"

// A page has no executable: what it ships comes from its origin.
actual fun programDirectory(): FilePath? = null
