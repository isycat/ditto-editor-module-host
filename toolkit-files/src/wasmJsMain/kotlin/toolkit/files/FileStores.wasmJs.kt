package toolkit.files

actual val systemFiles: FileStore get() = BrowserFileStore

actual val FilePath.shown: String get() = text

actual val shownSeparator: String = "/"
