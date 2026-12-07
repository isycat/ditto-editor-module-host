package com.isycat.editormodule

import toolkit.ui.CommandFailures
import androidx.compose.runtime.mutableStateListOf
import java.time.LocalTime

/**
 * What the console shows: the editor's own messages and the game's, newest last; kept on disk as well where [file] is
 * given, a message repeated noted there once the repeats end.
 */
class Log(private val capacity: Int = 5000, private val file: LogFile? = null) {
    enum class Level { INFO, WARNING, ERROR }

    class Entry(val time: LocalTime, val level: Level, val message: String, val detail: String?, val count: Int = 1)

    private val said = mutableStateListOf<Entry>()

    /**
     * What has been said so far, as a list that never changes: read from any thread, while others add. A composable
     * that reads it is composed again when a message is added. (The state list itself fails whoever is going through
     * it outside a composition the moment another thread adds to it.)
     */
    val entries: List<Entry> get() = said.toList()

    fun info(message: String) = add(Level.INFO, message, null)
    fun warning(message: String, detail: String? = null) = add(Level.WARNING, message, detail)
    fun error(message: String, failure: Throwable? = null) = add(Level.ERROR, message, failure?.stackTraceToString())

    /** This console as where the interface says a command a person chose failed. */
    val failures: CommandFailures get() = CommandFailures { message, failure -> error(message, failure) }

    /**
     * Repeats of the last message fold into it with a count, so a failure every frame stays one line. From any thread:
     * the interface's, the cooks' and the thumbnails' take turns.
     */
    @Synchronized
    fun add(level: Level, message: String, detail: String?) {
        val last = said.lastOrNull()
        if (last != null && last.level == level && last.message == message && last.detail == detail) {
            said[said.lastIndex] = Entry(LocalTime.now(), level, message, detail, last.count + 1)
            return
        }
        if (file != null) {
            if (last != null && last.count > 1) file.write(java.time.LocalDateTime.now(), last.level, "(the line before ${last.count} times in all, the last at ${last.time})")
            file.write(java.time.LocalDateTime.now(), level, message, detail)
        }
        said += Entry(LocalTime.now(), level, message, detail)
        if (said.size > capacity) said.removeRange(0, said.size - capacity)
        if (level != Level.INFO) System.err.println("${level.name.lowercase()}: $message")
    }

    @Synchronized
    fun clear() = said.clear()

    companion object {
        /**
         * [entries] with each message folded into its latest showing, counting every one, as the console's Collapse
         * shows them: a failure that repeats among other messages reads as one line, where it last happened.
         */
        fun collapse(entries: List<Entry>): List<Entry> {
            val latest = LinkedHashMap<Pair<Level, String>, Entry>()
            for (entry in entries) {
                val key = entry.level to entry.message
                val before = latest.remove(key)
                latest[key] = if (before == null) entry else Entry(entry.time, entry.level, entry.message, entry.detail, before.count + entry.count)
            }
            return latest.values.toList()
        }
    }
}
