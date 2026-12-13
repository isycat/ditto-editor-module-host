package toolkit.shell

import toolkit.files.FilePath

/** The JVM: a Process from a ProcessBuilder. */
actual class ChildProcess private constructor(private val process: Process) {
    actual val id: Long get() = process.pid()

    actual fun write(bytes: ByteArray, length: Int): Boolean = try {
        process.outputStream.write(bytes, 0, length)
        process.outputStream.flush()
        true
    } catch (_: java.io.IOException) {
        false
    }

    actual fun closeInput() {
        runCatching { process.outputStream.close() }
    }

    actual fun read(buffer: ByteArray): Int = try {
        process.inputStream.read(buffer)
    } catch (_: java.io.IOException) {
        -1
    }

    actual fun readErrors(buffer: ByteArray): Int = try {
        process.errorStream.read(buffer)
    } catch (_: java.io.IOException) {
        -1
    }

    actual fun waitFor(): Int = process.waitFor()

    actual val exitCode: Int? get() = if (process.isAlive) null else process.exitValue()

    actual fun end() {
        process.destroyForcibly()
    }

    actual fun close() {
        runCatching { process.outputStream.close() }
        runCatching { process.inputStream.close() }
        runCatching { process.errorStream.close() }
    }

    actual companion object {
        actual fun start(command: List<String>, directory: FilePath?, environment: Map<String, String>): ChildProcess? = try {
            val builder = ProcessBuilder(command)
            directory?.let { builder.directory(java.io.File(it.text)) }
            builder.environment().putAll(environment)
            ChildProcess(builder.start())
        } catch (_: java.io.IOException) {
            null
        }
    }
}
