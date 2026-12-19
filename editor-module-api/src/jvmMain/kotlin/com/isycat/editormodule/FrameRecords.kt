package com.isycat.editormodule

import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/**
 * The saving of the editor's views' frame records ([FrameRecord]), in the directory the program showing them names: each
 * view's record goes to a file of its own for this run of the editor, written again every [SAVE_EVERY_NANOS] while it draws and as the editor closes,
 * off the interface thread, so the file holds the last few minutes however the editor ends. The newest [KEPT] files are
 * kept and older ones removed.
 */
object FrameRecords {
    /** Saves are written one after another on a thread of their own. */
    private val writer = Executors.newSingleThreadExecutor { task -> Thread(task, "frame records").apply { isDaemon = true } }

    private val started: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))

    /** The file [name]'s record goes to in this run of the editor, in [directory], which the program showing the views names. */
    fun file(directory: Path, name: String): Path = directory.resolve("$started-$name.csv")

    /** Saves [record] as [name]'s, off this thread, when [SAVE_EVERY_NANOS] have passed since [savedAt] and it has new frames. */
    fun saveIfDue(directory: Path, nowNanos: Long, name: String, record: FrameRecord, saved: FrameRecord.Saved) {
        if (record.recorded == saved.frames || nowNanos - saved.at < SAVE_EVERY_NANOS) return
        save(directory, name, record, saved, nowNanos)
    }

    /** Saves [record] as [name]'s, off this thread, if it has frames since it was last saved. */
    fun save(directory: Path, name: String, record: FrameRecord, saved: FrameRecord.Saved, nowNanos: Long = System.nanoTime()) {
        if (record.recorded == saved.frames) return
        saved.at = nowNanos
        saved.frames = record.recorded
        val copy = record.copy()
        val target = file(directory, name)
        writer.execute { write(target, copy.csv()) }
    }

    /** Waits for the saves under way to be written, as the editor closes. */
    fun flush() {
        writer.submit {}.get()
    }

    private fun write(target: Path, text: String) {
        try {
            val directory = Files.createDirectories(target.parent)
            val written = Files.createTempFile(directory, ".frames", ".csv")
            Files.writeString(written, text)
            Files.move(written, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            Files.list(directory).use { files ->
                files.filter { it.fileName.toString().endsWith(".csv") && !it.fileName.toString().startsWith(".") }
                    .sorted(Comparator.comparing<Path, String> { it.fileName.toString() }.reversed())
                    .skip(KEPT.toLong()).forEach { Files.deleteIfExists(it) }
            }
        } catch (failure: java.io.IOException) {
            System.err.println("The frame record ${target.fileName} was not saved: ${failure.message}")
        }
    }

    /** How often a drawing view's record is saved: every half a minute. */
    const val SAVE_EVERY_NANOS = 30_000_000_000L

    /** Records kept: the newest, by the time their editor started. */
    const val KEPT = 40
}
