package com.isycat.editormodule

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import toolkit.files.Appending
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore

/**
 * What a run of the editor said in its console, kept in [files] as it is said, so a run that ended (or one on a machine
 * with no console to read) can be read afterwards: one file a run, `<program>-<time>-<run>.log` in [directory], [run]
 * naming this run (its process on the desktop, its tab in a browser). Each line goes through [FileStore.appending]: on
 * the desktop it is in the file as [write] returns, so a crash loses none of it. The newest [kept] runs' files stay and
 * older ones go, in [scope], and a run's file stops at [maxBytes], saying so, so a run that says the same thing for days
 * fills no disk. The same on every target.
 */
class LogFile(
    val directory: FilePath,
    program: String,
    run: String,
    private val files: FileStore,
    scope: CoroutineScope,
    private val maxBytes: Long = 8L shl 20,
    private val kept: Int = 20,
) : LogWriter {
    /** This run's file. */
    val file: FilePath = directory.resolve("$program-${stampText(nowMillis())}-$run.log")

    private val prefix = "$program-"
    private var out: Appending? = null
    private var written = 0L
    private var full = false

    init {
        try {
            out = files.appending(file)
        } catch (failure: Exception) {
            printError("$program: the console is not kept for this run: $directory could not be written (${failure.message})")
        }
        if (out != null) scope.launch { runCatching { removeOld() } }
    }

    override fun write(level: Log.Level, line: String, detail: String?) = write(nowMillis(), level, line, detail)

    /** Writes [line], and [detail] beneath it indented, said at [millis] (since 1970); a failure to write ends the file, never the editor. */
    fun write(millis: Long, level: Log.Level, line: String, detail: String? = null) = locked(this) {
        val to = out ?: return@locked
        if (full) return@locked
        val text = buildString {
            append(timeText(millis)).append(' ').append(level.name).append(' ').append(line).append('\n')
            detail?.lineSequence()?.forEach { append("    ").append(it).append('\n') }
        }
        if (written + text.length > maxBytes) {
            full = true
            to.append("${timeText(nowMillis())} INFO the rest of this run is not kept: its log reached ${maxBytes shr 20} MB\n")
        } else {
            to.append(text)
            written += text.length
        }
    }

    fun close() = locked(this) {
        out?.close()
        out = null
    }

    /** Lets the oldest runs' files go, keeping the newest [kept], this run's among them. */
    private suspend fun removeOld() {
        val runs = files.entries(directory).filter { it.kind == FileKind.FILE && it.path.name.startsWith(prefix) && it.path.name.endsWith(".log") }
        for (old in runs.map { it.path }.sortedByDescending { it.name }.drop(kept)) if (old != file) runCatching { files.delete(old) }
    }
}
