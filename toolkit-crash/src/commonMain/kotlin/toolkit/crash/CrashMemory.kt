package toolkit.crash

/**
 * The memory a [CrashContext]'s records are in, read and written little-endian, as the native handler reads it: memory
 * of the program's own until a run's directory maps a file there ([Crashes.install]). Each target has its own: a direct
 * buffer on the JVM, raw memory natively.
 */
internal interface CrashMemory {
    val size: Int

    fun byte(at: Int): Byte

    fun setByte(at: Int, value: Byte)

    fun short(at: Int): Short = ((byte(at).toInt() and 0xFF) or ((byte(at + 1).toInt() and 0xFF) shl 8)).toShort()

    fun setShort(at: Int, value: Short) {
        setByte(at, value.toByte())
        setByte(at + 1, (value.toInt() shr 8).toByte())
    }

    fun int(at: Int): Int = (short(at).toInt() and 0xFFFF) or (short(at + 2).toInt() shl 16)

    fun setInt(at: Int, value: Int) {
        setShort(at, value.toShort())
        setShort(at + 2, (value shr 16).toShort())
    }

    fun long(at: Int): Long = (int(at).toLong() and 0xFFFFFFFFL) or (int(at + 4).toLong() shl 32)

    fun setLong(at: Int, value: Long) {
        setInt(at, value.toInt())
        setInt(at + 4, (value shr 32).toInt())
    }

    fun bytes(at: Int, length: Int): ByteArray = ByteArray(length) { byte(at + it) }
}

/** Bytes read back from a file a run left. */
internal class ArrayMemory(private val bytes: ByteArray) : CrashMemory {
    override val size: Int get() = bytes.size

    override fun byte(at: Int): Byte = bytes[at]

    override fun setByte(at: Int, value: Byte) {
        bytes[at] = value
    }

    override fun bytes(at: Int, length: Int): ByteArray = bytes.copyOfRange(at, at + length)
}

/** [size] bytes of memory a native handler can read, zeroed, kept for the process's life. */
internal expect fun crashMemory(size: Int): CrashMemory

/** The time, in milliseconds since 1970, allocating nothing. */
internal expect fun epochMillis(): Long
