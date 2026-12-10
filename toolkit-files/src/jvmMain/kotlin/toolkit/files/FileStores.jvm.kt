package toolkit.files

actual val systemFiles: FileStore = SystemFileStore()

actual val FilePath.shown: String get() = path.toString()

actual val shownSeparator: String = java.io.File.separator

// A JVM program's executable is the Java runtime's: what it ships is on its class path.
actual fun programDirectory(): FilePath? = null
