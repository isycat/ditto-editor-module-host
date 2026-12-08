package com.isycat.editormodule

import java.io.Writer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * What a run of the editor said in its console, kept on disk as it is said, so a run that ended (or one on a machine
 * with no console to read) can be read afterwards: one file a run, `<program>-<time>-<pid>.log` in [directory], each line
 * written through at once so a crash loses none of it. The newest [kept] runs' files stay and older ones go, and a
 * run's file stops at [maxBytes], saying so, so a run that says the same thing for days fills no disk.
 */
class LogFile(val directory: Path, program: String, private val maxBytes: Long = 8L shl 20, private val kept: Int = 20) : LogWriter {
    /** This run's file. */
    val file: Path = directory.resolve("$program-${LocalDateTime.now().format(STAMP)}-${ProcessHandle.current().pid()}.log")

    private val prefix = "$program-"
    private var writer: Writer? = null
    private var written = 0L
    private var full = false

    init {
        runCatching {
            Files.createDirectories(directory)
            writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            removeOld()
        }.onFailure { System.err.println("$program: the console is not kept on disk for this run: $directory could not be written (${it.message})") }
    }

    override fun write(level: Log.Level, line: String, detail: String?) = write(LocalDateTime.now(), level, line, detail)

    /** Writes [line], and [detail] beneath it indented, at [time]; a failure to write ends the file, never the editor. */
    @Synchronized
    fun write(time: LocalDateTime, level: Log.Level, line: String, detail: String? = null) {
        val out = writer ?: return
        if (full) return
        try {
            val text = buildString {
                append(time.format(TIME)).append(' ').append(level.name).append(' ').append(line).append('\n')
                detail?.lineSequence()?.forEach { append("    ").append(it).append('\n') }
            }
            if (written + text.length > maxBytes) {
                full = true
                out.write("${LocalDateTime.now().format(TIME)} INFO the rest of this run is not kept: its log reached ${maxBytes shr 20} MB\n")
            } else {
                out.write(text)
                written += text.length
            }
            out.flush()
        } catch (failure: java.io.IOException) {
            close()
        }
    }

    @Synchronized
    fun close() {
        runCatching { writer?.close() }
        writer = null
    }

    /** Lets the oldest runs' files go, keeping the newest [kept], this run's among them. */
    private fun removeOld() {
        val runs = Files.list(directory).use { files -> files.filter { it.fileName.toString().let { name -> name.startsWith(prefix) && name.endsWith(".log") } }.toList() }
        for (old in runs.sortedByDescending { it.fileName.toString() }.drop(kept)) if (old != file) runCatching { Files.deleteIfExists(old) }
    }

    companion object {
        private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
    }
}
