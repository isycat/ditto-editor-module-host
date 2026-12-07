package toolkit.crash

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicIntegerArray

/**
 * Breadcrumbs: what the program is doing, kept where a crash report finds it whatever ends the process. Each is a [Value]
 * (one line, replaced as it changes, such as the GPU in use) or a [Trail] (the last few lines of something, such as the
 * last validation messages or the last submissions to the GPU). Writing one allocates nothing and never waits on
 * anything but another write to the same record, so the engine keeps them up to date every frame.
 *
 * They live in fixed records in one buffer: once a crash handler is installed, a file mapped into memory in the run's
 * directory ([Crashes.install]), which the system keeps even when the process is killed outright, so the next launch
 * still reads them. The native handler reads the same records (toolkit-crash-native/src/native/crash.c keeps the layout): a 64-byte header
 * (magic, record size, record count, whether the run ended cleanly), then records of an int sequence (0 while
 * unwritten), a short length, two spare bytes, a 56-byte name and the text.
 */
class CrashContext internal constructor(buffer: ByteBuffer) {
    @Volatile
    private var buffer: ByteBuffer = buffer.order(ByteOrder.LITTLE_ENDIAN)
    private val names = HashMap<String, IntArray>()
    private var used = 0
    private val sequence = AtomicInteger()

    /** Each record's writer, while one writes: two threads writing one record (a value set from both) take turns. */
    private val writing = AtomicIntegerArray(RECORDS)

    init {
        if (this.buffer.getLong(0) != MAGIC) format(this.buffer)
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
        private val next = AtomicInteger()

        fun add(text: CharSequence) {
            if (records == null) return
            context.write(records[Math.floorMod(next.getAndIncrement(), records.size)], text)
        }
    }

    /** What is kept now, each name's lines oldest first, as a report shows them. */
    @Synchronized
    fun snapshot(): List<Pair<String, List<String>>> = read(buffer)

    /** Whether the run ended cleanly, which its shutdown records: a run that ended otherwise is a crash. */
    internal var endedCleanly: Boolean
        get() = buffer.get(CLEAN) != 0.toByte()
        set(value) {
            buffer.put(CLEAN, if (value) 1 else 0)
        }

    internal val memory: ByteBuffer get() = buffer

    /** Moves every record into [target], which holds them from now on. */
    @Synchronized
    internal fun moveTo(target: ByteBuffer) {
        val ordered = target.order(ByteOrder.LITTLE_ENDIAN)
        val from = buffer
        // Every record held while it moves, so a write made meanwhile lands in the new buffer, not lost in the old.
        for (record in 0 until RECORDS) claim(record)
        try {
            for (i in 0 until minOf(from.capacity(), ordered.capacity())) ordered.put(i, from.get(i))
            if (ordered.getLong(0) != MAGIC) format(ordered)
            ordered.put(CLEAN, 0)
            buffer = ordered
        } finally {
            for (record in 0 until RECORDS) writing.set(record, 0)
        }
    }

    private fun claim(record: Int) {
        while (!writing.compareAndSet(record, 0, 1)) Thread.onSpinWait()
    }

    @Synchronized
    private fun reserve(name: String, count: Int): IntArray? {
        names[name]?.let { if (it.size == count) return it }
        if (used + count > RECORDS) return null
        val records = IntArray(count) { used + it }
        used += count
        names[name] = records
        val bytes = name.toByteArray(Charsets.UTF_8)
        for (record in records) {
            val at = offset(record)
            for (i in 0 until NAME) buffer.put(at + HEADER_BYTES + i, if (i < bytes.size) bytes[i] else 0)
        }
        return records
    }

    /** Writes [text] as UTF-8 into [record], cut to fit, marking it unwritten while it changes. */
    private fun write(record: Int, text: CharSequence) {
        claim(record)
        try {
            writeClaimed(record, text)
        } finally {
            writing.set(record, 0)
        }
    }

    private fun writeClaimed(record: Int, text: CharSequence) {
        val memory = buffer
        val at = offset(record)
        memory.putInt(at, 0)
        var length = 0
        val start = at + HEADER_BYTES + NAME
        var i = 0
        while (i < text.length) {
            var c = text[i].code
            if (Character.isHighSurrogate(text[i]) && i + 1 < text.length && Character.isLowSurrogate(text[i + 1])) {
                c = Character.toCodePoint(text[i], text[i + 1])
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
                1 -> memory.put(start + length, c.toByte())
                2 -> {
                    memory.put(start + length, (0xC0 or (c shr 6)).toByte())
                    memory.put(start + length + 1, (0x80 or (c and 0x3F)).toByte())
                }
                3 -> {
                    memory.put(start + length, (0xE0 or (c shr 12)).toByte())
                    memory.put(start + length + 1, (0x80 or ((c shr 6) and 0x3F)).toByte())
                    memory.put(start + length + 2, (0x80 or (c and 0x3F)).toByte())
                }
                else -> {
                    memory.put(start + length, (0xF0 or (c shr 18)).toByte())
                    memory.put(start + length + 1, (0x80 or ((c shr 12) and 0x3F)).toByte())
                    memory.put(start + length + 2, (0x80 or ((c shr 6) and 0x3F)).toByte())
                    memory.put(start + length + 3, (0x80 or (c and 0x3F)).toByte())
                }
            }
            length += bytes
            i++
        }
        memory.putShort(at + 4, length.toShort())
        memory.putInt(at, sequence.incrementAndGet().let { if (it == 0) sequence.incrementAndGet() else it })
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

        /** The bytes a context takes. */
        const val SIZE = HEADER + RECORD * RECORDS

        private fun offset(record: Int) = HEADER + record * RECORD

        private fun format(buffer: ByteBuffer) {
            for (i in 0 until SIZE) buffer.put(i, 0)
            buffer.putLong(0, MAGIC)
            buffer.putInt(8, RECORD)
            buffer.putInt(12, RECORDS)
        }

        /** A context in memory only, until a crash handler maps it to a file. */
        internal fun inMemory(): CrashContext = CrashContext(ByteBuffer.allocateDirect(SIZE))

        /**
         * The breadcrumbs in [bytes] (a context's memory, as a run left it), each name's lines oldest first, names in the
         * order they were first written; empty where [bytes] holds none.
         */
        fun read(bytes: ByteBuffer): List<Pair<String, List<String>>> {
            val memory = bytes.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            if (memory.capacity() < HEADER || memory.getLong(0) != MAGIC) return emptyList()
            val size = memory.getInt(8)
            val count = memory.getInt(12)
            if (size <= HEADER_BYTES + NAME || HEADER.toLong() + size.toLong() * count > memory.capacity()) return emptyList()
            class Line(val name: String, val first: Int, val sequence: Int, val text: String)
            val firstOf = HashMap<String, Int>()
            val lines = ArrayList<Line>()
            for (record in 0 until count) {
                val at = HEADER + record * size
                val name = ByteArray(NAME).also { memory.get(at + HEADER_BYTES, it) }.let { raw ->
                    String(raw, 0, raw.indexOf(0).let { if (it < 0) NAME else it }, Charsets.UTF_8)
                }
                if (name.isEmpty()) continue
                val first = firstOf.getOrPut(name) { record }
                val sequence = memory.getInt(at)
                if (sequence == 0) continue
                val length = (memory.getShort(at + 4).toInt() and 0xFFFF).coerceAtMost(size - HEADER_BYTES - NAME)
                val text = ByteArray(length).also { memory.get(at + HEADER_BYTES + NAME, it) }.toString(Charsets.UTF_8)
                lines += Line(name, first, sequence, text)
            }
            return lines.sortedWith(compareBy<Line> { it.first }.thenBy { it.sequence })
                .groupBy { it.name }.map { (name, group) -> name to group.map { it.text } }
        }

        /** Whether the run that left [bytes] ended cleanly. */
        internal fun endedCleanly(bytes: ByteBuffer): Boolean = bytes.capacity() > CLEAN && bytes.get(CLEAN) != 0.toByte()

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
