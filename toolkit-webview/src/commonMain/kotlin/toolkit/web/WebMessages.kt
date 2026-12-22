package toolkit.web

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * What toolkit-web, the program a page is drawn in, is asked and what it says back, as its web.h names them: each
 * [length: u32][kind: u8][length - 1 bytes], little-endian.
 */

/** Writes one message, its length put in as it is taken ([bytes]). */
internal class WebMessage(kind: Int) {
    private var bytes = ByteArray(64)
    private var size = 4

    init {
        byte(kind)
    }

    private fun room(more: Int) {
        if (size + more > bytes.size) bytes = bytes.copyOf(maxOf(bytes.size * 2, size + more))
    }

    fun byte(value: Int): WebMessage {
        room(1)
        bytes[size++] = value.toByte()
        return this
    }

    fun flag(value: Boolean): WebMessage = byte(if (value) 1 else 0)

    fun int(value: Int): WebMessage {
        for (i in 0 until 4) byte(value ushr (8 * i))
        return this
    }

    fun float(value: Float): WebMessage = int(value.toRawBits())

    fun bytes(value: ByteArray): WebMessage {
        room(value.size)
        value.copyInto(bytes, size)
        size += value.size
        return this
    }

    /** A text with its length before it, for one that more follows. */
    fun text(value: String): WebMessage = value.encodeToByteArray().let { int(it.size).bytes(it) }

    fun bytes(): ByteArray {
        val whole = bytes.copyOf(size)
        for (i in 0 until 4) whole[i] = ((size - 4) ushr (8 * i)).toByte()
        return whole
    }

    companion object {
        fun size(width: Int, height: Int, scale: Float) = WebMessage(1).int(width).int(height).float(scale).bytes()

        fun show(address: String, text: String) = WebMessage(2).text(address).bytes(text.encodeToByteArray()).bytes()

        fun mouse(what: Int, button: Int, clicks: Int, modifiers: Int, held: Int, x: Float, y: Float) =
            WebMessage(3).byte(what).byte(button).byte(clicks).byte(modifiers).byte(held).float(x).float(y).bytes()

        fun wheel(modifiers: Int, x: Float, y: Float, across: Float, down: Float) = WebMessage(4).byte(modifiers).float(x).float(y).float(across).float(down).bytes()

        fun key(down: Boolean, modifiers: Int, repeated: Boolean, key: PageKey) =
            WebMessage(5).flag(down).byte(modifiers).flag(repeated).int(key.virtual).text(key.code).text(key.name).bytes(key.text.encodeToByteArray()).bytes()

        fun focus(focused: Boolean) = WebMessage(6).flag(focused).bytes()

        fun taken() = WebMessage(7).bytes()

        fun choose(index: Int) = WebMessage(8).int(index).bytes()

        const val MOVE = 0
        const val DOWN = 1
        const val UP = 2
        const val LEAVE = 3

        const val SHIFT = 1
        const val CTRL = 2
        const val ALT = 4
        const val META = 8
    }
}

/** What toolkit-web says of the page, but for its pictures. */
internal sealed interface WebNews {
    /** The pointer's shape over the page, as CSS names it. */
    class Pointer(val shape: String) : WebNews

    /** The person followed a link out of the page. */
    class Link(val address: String) : WebNews

    /** A choice (`<select>`) opened: its lower left corner and its width in the page's pixels, its options and the one chosen. */
    class Choice(val x: Float, val y: Float, val width: Float, val chosen: Int, val options: List<Option>) : WebNews {
        class Option(val text: String, val enabled: Boolean, val group: String)
    }

    /** No page shows: why, and what the system says of it. */
    class Failed(val why: Int, val said: String) : WebNews

    companion object {
        const val PICTURE = 1
        private const val POINTER = 2
        private const val LINK = 3
        private const val FAILED = 4
        private const val CHOICE = 5

        /** The page asked for last stands: the next picture is of it. */
        const val STANDS = 6

        /** What [body], a message of [kind], says; null for one that says nothing here. */
        fun of(kind: Int, body: ByteArray): WebNews? = when (kind) {
            POINTER -> Pointer(body.decodeToString())
            LINK -> Link(body.decodeToString())
            FAILED -> Failed(body.firstOrNull()?.toInt() ?: WebFailure.ENDED, body.decodeToString(minOf(1, body.size), body.size))
            CHOICE -> choice(body.decodeToString())
            else -> null
        }

        private fun choice(text: String): Choice? = runCatching {
            val said = Json.parseToJsonElement(text).jsonObject
            fun number(name: String) = said.getValue(name).jsonPrimitive.float
            Choice(
                number("x"), number("y"), number("width"), said.getValue("chosen").jsonPrimitive.int,
                said.getValue("options").jsonArray.map { option ->
                    val fields = option.jsonObject
                    Choice.Option(fields.getValue("text").jsonPrimitive.content, !fields.getValue("disabled").jsonPrimitive.boolean, fields.getValue("group").jsonPrimitive.content)
                },
            )
        }.getOrNull()
    }
}

/** Reads toolkit-web's messages from the bytes it writes, in whatever pieces they come. */
internal class WebReader(private val read: (ByteArray) -> Int) {
    private val buffer = ByteArray(1 shl 16)
    private var at = 0
    private var end = 0

    /** Fills [into] from [from] to [until]; false where the messages ended. */
    fun fill(into: ByteArray, from: Int = 0, until: Int = into.size): Boolean {
        var filled = from
        while (filled < until) {
            if (at == end) {
                end = read(buffer)
                at = 0
                if (end <= 0) {
                    end = 0
                    return false
                }
            }
            val taken = minOf(end - at, until - filled)
            buffer.copyInto(into, filled, at, at + taken)
            at += taken
            filled += taken
        }
        return true
    }
}

internal fun ByteArray.intAt(at: Int): Int =
    (this[at].toInt() and 0xff) or ((this[at + 1].toInt() and 0xff) shl 8) or ((this[at + 2].toInt() and 0xff) shl 16) or ((this[at + 3].toInt() and 0xff) shl 24)
