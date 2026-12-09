package com.isycat.editormodule.services

/** Writes a message: the arguments or the result of one call, in the order the reader takes them. Little-endian. */
class MessageWriter {
    private var bytes = ByteArray(64)
    private var size = 0

    fun int(value: Int) {
        room(4)
        for (i in 0 until 4) bytes[size++] = (value ushr (8 * i)).toByte()
    }

    fun long(value: Long) {
        room(8)
        for (i in 0 until 8) bytes[size++] = (value ushr (8 * i)).toByte()
    }

    fun boolean(value: Boolean) {
        room(1)
        bytes[size++] = if (value) 1 else 0
    }

    fun bytes(value: ByteArray) {
        int(value.size)
        room(value.size)
        value.copyInto(bytes, size)
        size += value.size
    }

    fun string(value: String) = bytes(value.encodeToByteArray())

    fun <T> list(values: List<T>, write: MessageWriter.(T) -> Unit) {
        int(values.size)
        for (value in values) write(value)
    }

    fun toBytes(): ByteArray = bytes.copyOf(size)

    private fun room(more: Int) {
        if (size + more > bytes.size) bytes = bytes.copyOf(maxOf(bytes.size * 2, size + more))
    }
}

/** Reads a message [MessageWriter] wrote, in the order it wrote it. */
class MessageReader(private val bytes: ByteArray) {
    private var at = 0

    fun int(): Int {
        need(4)
        var value = 0
        for (i in 0 until 4) value = value or ((bytes[at++].toInt() and 0xff) shl (8 * i))
        return value
    }

    fun long(): Long {
        need(8)
        var value = 0L
        for (i in 0 until 8) value = value or ((bytes[at++].toLong() and 0xff) shl (8 * i))
        return value
    }

    fun boolean(): Boolean {
        need(1)
        return bytes[at++] != 0.toByte()
    }

    fun bytes(): ByteArray {
        val count = int()
        need(count)
        return bytes.copyOfRange(at, at + count).also { at += count }
    }

    fun string(): String = bytes().decodeToString(throwOnInvalidSequence = true)

    fun <T> list(read: MessageReader.() -> T): List<T> = List(int()) { read() }

    /** Whether every byte was read: a reader that stops short read another version's message. */
    val atEnd: Boolean get() = at == bytes.size

    private fun need(count: Int) {
        if (count < 0 || at + count > bytes.size) throw IllegalArgumentException("A message ended $count bytes early, at $at of ${bytes.size}")
    }
}
