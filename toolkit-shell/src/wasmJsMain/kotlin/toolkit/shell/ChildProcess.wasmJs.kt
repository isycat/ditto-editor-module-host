package toolkit.shell

import toolkit.files.FilePath

/** A page starts no program: [start] gives none. */
actual class ChildProcess private constructor() {
    actual val id: Long get() = 0
    actual fun write(bytes: ByteArray, length: Int): Boolean = false
    actual fun closeInput() {}
    actual fun read(buffer: ByteArray): Int = -1
    actual fun readErrors(buffer: ByteArray): Int = -1
    actual fun waitFor(): Int = 0
    actual val exitCode: Int? get() = 0
    actual fun end() {}
    actual fun close() {}

    actual companion object {
        actual fun start(command: List<String>, directory: FilePath?, environment: Map<String, String>): ChildProcess? = null
    }
}
