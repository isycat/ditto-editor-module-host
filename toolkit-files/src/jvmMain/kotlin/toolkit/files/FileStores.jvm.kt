package toolkit.files

actual val systemFiles: FileStore = SystemFileStore()

actual val FilePath.shown: String get() = path.toString()

actual val shownSeparator: String = java.io.File.separator
