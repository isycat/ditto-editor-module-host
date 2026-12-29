package toolkit.crash

import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicIntArray
import kotlin.concurrent.atomics.fetchAndIncrement
import kotlin.concurrent.atomics.incrementAndFetch
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Breadcrumbs: what the program is doing, kept where a crash report finds it whatever ends the process. Each is a [Value]
 * (one line, replaced as it changes, such as the GPU in use) or a [Trail] (the last few lines of something, such as the
 * last validation messages or the last submissions to the GPU). Writing one allocates nothing and never waits on
 * anything but another write to the same record, so the engine keeps them up to date every frame.
 *
 * They live in fixed records in one block of memory ([CrashMemory]): once a crash handler is installed, a file mapped into
 * memory in the run's directory ([Crashes.install]), which the system keeps even when the process is killed outright, so
 * the next launch still reads them. The native handler reads the same records (toolkit-crash-native/src/native/crash.c
 * keeps the layout): a 64-byte header (magic, record size, record count, whether the run ended cleanly, when it last wrote), then records of
 * an int sequence (0 while unwritten), a short length, two spare bytes, a 56-byte name and the text, little-endian.
 */
class CrashContext internal constructor(memory: CrashMemory) {
    @Volatile
    private var memory: CrashMemory = memory
    private val names = HashMap<String, IntArray>()
    private var used = 0
    private val sequence = AtomicInt(0)
    private val lock = SynchronizedObject()

    /** Each record's writer, while one writes: two threads writing one record (a value set from both) take turns. */
    private val writing = AtomicIntArray(RECORDS)

    init {
        if (memory.long(0) != MAGIC) format(memory)
    }

    /** One line under [name], replaced each time it is set. */
    fun value(name: String): Value = Value(this, reserve(name, 1)?.get(0) ?: -1)

    /** The last [lines] lines under [name], oldest dropped first. */
    fun trail(name: String, lines: Int): Trail = Trail(this, reserve(name, lines))

    class Value internal constructor(private val context: CrashContext, private val record: Int) {
        fun set(text: CharSequence) {
            if (record >= 0) context.write(record, text)
        }
    }

    class Trail internal constructor(private val context: CrashContext, private val records: IntArray?) {
        private val next = AtomicInt(0)

        fun add(text: CharSequence) {
            if (records == null) return
            context.write(records[next.fetchAndIncrement().mod(records.size)], text)
        }
    }

    /**
     * The program is alive now, whatever it does: a run that is killed is said to have ended at this moment at the earliest,
     * as at its last breadcrumb. The system does not update the file's own time as memory mapped from it changes (Windows).
     */
    fun alive() = memory.setLong(TIME, epochMillis())

    /** What is kept now, each name's lines oldest first, as a report shows them. */
    fun snapshot(): List<Pair<String, List<String>>> = synchronized(lock) { read(memory) }

    /** Whether the run ended cleanly, which its shutdown records: a run that ended otherwise is a crash. */
    internal var endedCleanly: Boolean
        get() = memory.byte(CLEAN) != 0.toByte()
        set(value) {
            memory.setByte(CLEAN, if (value) 1 else 0)
        }

    /** The memory the records are in now, which a native handler is given to read. */
    internal val current: CrashMemory get() = memory

    /** Moves every record into [target], which holds them from now on. */
    internal fun moveTo(target: CrashMemory): Unit = synchronized(lock) {
        val from = memory
        // Every record held while it moves, so a write made meanwhile lands in the new memory, not lost in the old.
        for (record in 0 until RECORDS) claim(record)
        try {
            for (i in 0 until minOf(from.size, target.size)) target.setByte(i, from.byte(i))
            if (target.long(0) != MAGIC) format(target)
            target.setByte(CLEAN, 0)
            memory = target
            alive()
        } finally {
            for (record in 0 until RECORDS) writing.storeAt(record, 0)
        }
    }

    private fun claim(record: Int) {
        while (!writing.compareAndSetAt(record, 0, 1)) {
            // Another write of the same record, a few hundred bytes long: it ends at once.
        }
    }

    private fun reserve(name: String, count: Int): IntArray? = synchronized(lock) {
        names[name]?.let { if (it.size == count) return it }
        if (used + count > RECORDS) return null
        val records = IntArray(count) { used + it }
        used += count
        names[name] = records
        val bytes = name.encodeToByteArray()
        for (record in records) {
            val at = offset(record)
            for (i in 0 until NAME) memory.setByte(at + HEADER_BYTES + i, if (i < bytes.size) bytes[i] else 0)
        }
        records
    }

    /** Writes [text] as UTF-8 into [record], cut to fit, marking it unwritten while it changes. */
    private fun write(record: Int, text: CharSequence) {
        claim(record)
        try {
            writeClaimed(record, text)
        } finally {
            writing.storeAt(record, 0)
        }
    }

    private fun writeClaimed(record: Int, text: CharSequence) {
        val memory = memory
        val at = offset(record)
        memory.setInt(at, 0)
        var length = 0
        val start = at + HEADER_BYTES + NAME
        var i = 0
        while (i < text.length) {
            var c = text[i].code
            if (text[i].isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
                c = 0x10000 + ((c - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
                i++
            }
            val bytes = when {
                c < 0x80 -> 1
                c < 0x800 -> 2
                c < 0x10000 -> 3
                else -> 4
            }
            if (length + bytes > TEXT) break
            when (bytes) {
                1 -> memory.setByte(start + length, c.toByte())
                2 -> {
                    memory.setByte(start + length, (0xC0 or (c shr 6)).toByte())
                    memory.setByte(start + length + 1, (0x80 or (c and 0x3F)).toByte())
                }
                3 -> {
                    memory.setByte(start + length, (0xE0 or (c shr 12)).toByte())
                    memory.setByte(start + length + 1, (0x80 or ((c shr 6) and 0x3F)).toByte())
                    memory.setByte(start + length + 2, (0x80 or (c and 0x3F)).toByte())
                }
                else -> {
                    memory.setByte(start + length, (0xF0 or (c shr 18)).toByte())
                    memory.setByte(start + length + 1, (0x80 or ((c shr 12) and 0x3F)).toByte())
                    memory.setByte(start + length + 2, (0x80 or ((c shr 6) and 0x3F)).toByte())
                    memory.setByte(start + length + 3, (0x80 or (c and 0x3F)).toByte())
                }
            }
            length += bytes
            i++
        }
        memory.setShort(at + 4, length.toShort())
        memory.setInt(at, sequence.incrementAndFetch().let { if (it == 0) sequence.incrementAndFetch() else it })
        memory.setLong(TIME, epochMillis())
    }

    companion object {
        /** "MSCTX001", little-endian. */
        internal const val MAGIC = 0x313030585443534DL
        internal const val HEADER = 64
        private const val HEADER_BYTES = 8
        private const val NAME = 56
        internal const val RECORD = 1024
        private const val TEXT = RECORD - HEADER_BYTES - NAME
        internal const val RECORDS = 256
        private const val CLEAN = 16
        private const val TIME = 24

        /** The bytes a context takes. */
        const val SIZE = HEADER + RECORD * RECORDS

        private fun offset(record: Int) = HEADER + record * RECORD

        private fun format(memory: CrashMemory) {
            for (i in 0 until SIZE) memory.setByte(i, 0)
            memory.setLong(0, MAGIC)
            memory.setInt(8, RECORD)
            memory.setInt(12, RECORDS)
        }

        /** A context in memory only, until a crash handler maps it to a file. */
        internal fun inMemory(): CrashContext = CrashContext(crashMemory(SIZE))

        /**
         * The breadcrumbs in [bytes] (a context's memory, as a run left it), each name's lines oldest first, names in the
         * order they were first written; empty where [bytes] holds none.
         */
        fun read(bytes: ByteArray): List<Pair<String, List<String>>> = read(ArrayMemory(bytes))

        internal fun read(memory: CrashMemory): List<Pair<String, List<String>>> {
            if (memory.size < HEADER || memory.long(0) != MAGIC) return emptyList()
            val size = memory.int(8)
            val count = memory.int(12)
            if (size <= HEADER_BYTES + NAME || HEADER.toLong() + size.toLong() * count > memory.size) return emptyList()
            class Line(val name: String, val first: Int, val sequence: Int, val text: String)
            val firstOf = HashMap<String, Int>()
            val lines = ArrayList<Line>()
            for (record in 0 until count) {
                val at = HEADER + record * size
                val name = memory.bytes(at + HEADER_BYTES, NAME).let { raw ->
                    raw.decodeToString(0, raw.indexOf(0).let { if (it < 0) NAME else it })
                }
                if (name.isEmpty()) continue
                val first = firstOf.getOrPut(name) { record }
                val sequence = memory.int(at)
                if (sequence == 0) continue
                val length = (memory.short(at + 4).toInt() and 0xFFFF).coerceAtMost(size - HEADER_BYTES - NAME)
                val text = memory.bytes(at + HEADER_BYTES + NAME, length).decodeToString()
                lines += Line(name, first, sequence, text)
            }
            return lines.sortedWith(compareBy<Line> { it.first }.thenBy { it.sequence })
                .groupBy { it.name }.map { (name, group) -> name to group.map { it.text } }
        }

        /** Whether the run that left [bytes] ended cleanly. */
        internal fun endedCleanly(bytes: ByteArray): Boolean = bytes.size > CLEAN && bytes[CLEAN] != 0.toByte()

        /** When the run that left [bytes] last wrote, in milliseconds since 1970; null where it says none (a run of an older toolkit). */
        internal fun lastWritten(bytes: ByteArray): Long? =
            if (bytes.size < HEADER) null else ArrayMemory(bytes).let { if (it.long(0) == MAGIC) it.long(TIME) else 0 }.takeIf { it > 0 }

        /** [read] as a report shows it. */
        fun describe(breadcrumbs: List<Pair<String, List<String>>>): String = buildString {
            if (breadcrumbs.isEmpty()) return@buildString
            append("What the program was doing (its breadcrumbs, oldest first):\n")
            for ((name, lines) in breadcrumbs) {
                append("  ").append(name).append(":\n")
                for (line in lines) append("    ").append(line).append('\n')
            }
        }
    }
}
