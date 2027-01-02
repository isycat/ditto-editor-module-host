package com.isycat.editormodule

import toolkit.ui.CommandFailures
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.Snapshot

/**
 * What the console shows: the editor's own messages and the game's, newest last; kept as well where [file] is given (on
 * any target a [LogFile]), a message repeated noted there once the repeats end.
 */
class Log(private val capacity: Int = 5000, private val file: LogWriter? = null) {
    enum class Level { INFO, WARNING, ERROR }

    /** A message as said: [time] when it was last said, in milliseconds since 1970, and [count] how often. */
    class Entry internal constructor(
        val time: Long,
        val level: Level,
        val message: String,
        /** The different details it was said with, as the stacks of different failures, the latest said first. */
        internal val details: List<String>,
        val count: Int,
        /** Whether it was said with more than are kept ([MOST_DETAILS]). */
        internal val dropped: Boolean = false,
    ) {
        constructor(time: Long, level: Level, message: String, detail: String?, count: Int = 1) : this(time, level, message, listOfNotNull(detail), count)

        /** What came with it, as a failure's stack: each different one, the latest said first; null where nothing did. */
        val detail: String? by lazy(LazyThreadSafetyMode.PUBLICATION) {
            if (details.size < 2 && !dropped) details.firstOrNull()
            else details.joinToString("\n\n") { it.trimEnd() } + if (dropped) "\n\n(said with others too, which are not kept)" else ""
        }

        /** This message said again as [later] was: one entry, at its time, with the details of both. */
        internal fun and(later: Entry): Entry {
            var kept = details
            var dropped = dropped || later.dropped
            for (detail in later.details.asReversed()) {
                val known = kept.indexOfFirst { same(it, detail) }
                if (known < 0 && kept.size >= MOST_DETAILS) dropped = true
                else if (known != 0) kept = listOf(detail) + if (known < 0) kept else kept.filterIndexed { index, _ -> index != known }
            }
            return Entry(later.time, level, message, kept, count + later.count, dropped)
        }

        private companion object {
            /** An object's hash as the runtime prints it, another at each failure of a coroutine's. */
            val HASH = Regex("@[0-9a-f]{5,8}\\b")

            fun same(one: String, other: String) = one == other || HASH.replace(one, "@") == HASH.replace(other, "@")
        }
    }

    /**
     * Made in a snapshot of its own, it has the record every snapshot reads: the first to say something may be another
     * thread, in the middle of a composition that then reads it.
     */
    private val said = Snapshot.global { Snapshot.withMutableSnapshot { mutableStateListOf<Entry>() } }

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
    val failures: CommandFailures = CommandFailures { message, failure -> error(message, failure) }

    /**
     * Repeats of the last message fold into it with a count, so a failure every frame stays one line, however its stacks
     * differ: it keeps each different one ([Entry.detail]), and so does the file, as it is said. From any thread:
     * the interface's, the cooks' and the thumbnails' take turns.
     */
    fun add(level: Level, message: String, detail: String?) = locked(this) { adding(level, message, detail) }

    private fun adding(level: Level, message: String, detail: String?) {
        val last = said.lastOrNull()
        if (last != null && last.level == level && last.message == message) {
            val both = last.and(Entry(nowMillis(), level, message, detail))
            said[said.lastIndex] = both
            if (both.details.size > last.details.size) file?.write(level, message, detail)
            return
        }
        if (file != null) {
            if (last != null && last.count > 1) file.write(last.level, "(the message before ${last.count} times in all, the last at ${clockText(last.time)})")
            file.write(level, message, detail)
        }
        said += Entry(nowMillis(), level, message, detail)
        if (said.size > capacity) said.removeRange(0, said.size - capacity)
        if (level != Level.INFO) printError("${level.name.lowercase()}: $message")
    }

    fun clear() = locked(this) { said.clear() }

    companion object {
        /**
         * [entries] with each message folded into its latest showing, counting every one, as the console's Collapse
         * shows them: a failure that repeats among other messages reads as one line, where it last happened, with each
         * different detail it was said with.
         */
        fun collapse(entries: List<Entry>): List<Entry> {
            val latest = LinkedHashMap<Pair<Level, String>, Entry>()
            for (entry in entries) {
                val key = entry.level to entry.message
                val before = latest.remove(key)
                latest[key] = before?.and(entry) ?: entry
            }
            return latest.values.toList()
        }

        /** How many different details one entry keeps, the first said: a failure may have a new one each time. */
        private const val MOST_DETAILS = 5
    }
}

/** Where a [Log] keeps what is said, line by line, as it is said: a [LogFile]. */
fun interface LogWriter {
    /** Keeps [line], and [detail] beneath it, said now at [level]. */
    fun write(level: Log.Level, line: String, detail: String?)

    fun write(level: Log.Level, line: String) = write(level, line, null)
}

/** Runs [work] while holding [lock] against other threads, where the platform has them. */
internal expect inline fun <T> locked(lock: Any, work: () -> T): T

/** Now, in milliseconds since 1970. */
internal expect fun nowMillis(): Long

/** [millis]'s date and time of day where the program runs: year, month (1 to 12), day, hours, minutes and seconds. */
internal expect fun localFields(millis: Long): IntArray

/** [millis]'s time of day where the program runs, as a log reads it: `14:03:07.250`. */
internal fun clockText(millis: Long): String {
    val at = localFields(millis)
    return "${two(at[3])}:${two(at[4])}:${two(at[5])}.${(millis % 1000).toString().padStart(3, '0')}"
}

/** [millis]'s date and time where the program runs, as a log's lines read it: `2026-12-08 14:03:07.250`. */
internal fun timeText(millis: Long): String {
    val at = localFields(millis)
    return "${at[0]}-${two(at[1])}-${two(at[2])} ${clockText(millis)}"
}

/** [millis] as a log file's name holds it: `20261208-140307`. */
internal fun stampText(millis: Long): String {
    val at = localFields(millis)
    return "${at[0]}${two(at[1])}${two(at[2])}-${two(at[3])}${two(at[4])}${two(at[5])}"
}

private fun two(n: Int) = n.toString().padStart(2, '0')

/** Says [line] where the program's errors go. */
internal expect fun printError(line: String)
