@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class, UnsafeWasmMemoryApi::class)

package toolkit.ui

import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.time.TimeSource
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.wasmMemory
import kotlin.wasm.unsafe.withScopedMemoryAllocator
import org.khronos.webgl.Int8Array

private fun newBytes(size: Int): Int8Array = js("new Int8Array(size)")

/** Copies [length] bytes of [from], from [at], into this module's own memory at [address]. */
private fun intoMemory(from: Int8Array, at: Int, address: Int, length: Int) = intoMemory(wasmMemory, from, at, address, length)

private fun intoMemory(memory: JsAny, from: Int8Array, at: Int, address: Int, length: Int): Unit =
    js("new Uint8Array(memory.buffer, address, length).set(new Uint8Array(from.buffer, from.byteOffset + at, length))")

/** Copies [length] bytes of this module's own memory at [address] into [into], from [at]. */
private fun fromMemory(into: Int8Array, at: Int, address: Int, length: Int) = fromMemory(wasmMemory, into, at, address, length)

private fun fromMemory(memory: JsAny, into: Int8Array, at: Int, address: Int, length: Int): Unit =
    js("new Uint8Array(into.buffer, into.byteOffset + at, length).set(new Uint8Array(memory.buffer, address, length))")

@JsFun("(task) => setTimeout(task, 0)")
private external fun later(task: () -> Unit)

/**
 * Bytes between the page and Kotlin: a file fetched, picked or read from the browser's storage comes as the page's
 * bytes, and Kotlin's arrays on the web lie elsewhere. They cross a stretch at a time through this module's own
 * memory, not a byte a call, which the standard library's `toByteArray` and `toInt8Array` make and which costs half a
 * second for a recording of a few minutes; and where there is a thread to leave ([kotlin], [page]) the page draws
 * and answers between stretches.
 */
object WebBytes {
    /** The bytes that cross at once: this module's memory grows by a piece, not by all of a file. */
    private const val PIECE = 1 shl 16

    /** Seconds of copying before the page is let draw. */
    private const val TURN = 0.006

    /** [bytes] as Kotlin holds them, all at once. */
    fun toKotlin(bytes: Int8Array): ByteArray {
        val out = ByteArray(bytes.length)
        takeBytes(bytes, 0, out, 0, out.size)
        return out
    }

    /** [bytes] as the page holds them, all at once. */
    fun toPage(bytes: ByteArray): Int8Array {
        val out = newBytes(bytes.size)
        putBytes(bytes, 0, out, 0, bytes.size)
        return out
    }

    /** [toKotlin], the page drawing and answering meanwhile. */
    suspend fun kotlin(bytes: Int8Array): ByteArray {
        val out = ByteArray(bytes.length)
        inTurns(out.size) { at, count -> takeBytes(bytes, at, out, at, count) }
        return out
    }

    /** [toPage], the page drawing and answering meanwhile. */
    suspend fun page(bytes: ByteArray): Int8Array {
        val out = newBytes(bytes.size)
        inTurns(bytes.size) { at, count -> putBytes(bytes, at, out, at, count) }
        return out
    }

    /**
     * [bytes] as Kotlin holds a long file, in pieces of [piece] bytes (the last of what is left), the page drawing and
     * answering meanwhile: one array of all of a recording stops a page for a moment as it is made, and pieces do not.
     */
    suspend fun pieces(bytes: Int8Array, piece: Int): Array<ByteArray> {
        val size = bytes.length
        val out = arrayOfNulls<ByteArray>((size + piece - 1) / piece)
        var since = TimeSource.Monotonic.markNow()
        for (i in out.indices) {
            val at = i * piece
            val made = ByteArray(minOf(piece, size - at))
            takeBytes(bytes, at, made, 0, made.size)
            out[i] = made
            since = rested(since)
        }
        @Suppress("UNCHECKED_CAST")
        return out as Array<ByteArray>
    }

    /** Copies [count] of the page's [from], from [first], into [into] from [at]: a part of a file as it arrives. */
    fun take(from: Int8Array, first: Int, into: ByteArray, at: Int, count: Int) {
        require(first >= 0 && at >= 0 && count >= 0 && first + count <= from.length && at + count <= into.size) { "$count bytes from $first of ${from.length} to $at of ${into.size}" }
        takeBytes(from, first, into, at, count)
    }

    /** As many bytes as the page holds them, all zero, for [put] to fill. */
    fun ofSize(size: Int): Int8Array = newBytes(size)

    /** Copies [count] of [from], from [first], into the page's [into] from [at]: a stretch of a file held in pieces. */
    fun put(from: ByteArray, first: Int, into: Int8Array, at: Int, count: Int) {
        require(first >= 0 && at >= 0 && count >= 0 && first + count <= from.size && at + count <= into.length) { "$count bytes from $first of ${from.size} to $at of ${into.length}" }
        putBytes(from, first, into, at, count)
    }

    /**
     * Lets the page draw and answer where it has been kept from it for long enough since [since]; gives the mark to
     * count from next. For what copies a file a stretch at a time itself ([put]).
     */
    suspend fun rested(since: TimeSource.Monotonic.ValueTimeMark): TimeSource.Monotonic.ValueTimeMark {
        if (since.elapsedNow().inWholeMicroseconds < TURN * 1e6) return since
        suspendCoroutine { rest -> later { rest.resume(Unit) } }
        return TimeSource.Monotonic.markNow()
    }

    private suspend inline fun inTurns(size: Int, copy: (at: Int, count: Int) -> Unit) {
        var at = 0
        var since = TimeSource.Monotonic.markNow()
        while (at < size) {
            val count = minOf(16 * PIECE, size - at)
            copy(at, count)
            at += count
            if (at < size && since.elapsedNow().inWholeMicroseconds >= TURN * 1e6) {
                suspendCoroutine { rest -> later { rest.resume(Unit) } }
                since = TimeSource.Monotonic.markNow()
            }
        }
    }

    /** [count] of the page's [from], from [first], into [into] from [at]. */
    private fun takeBytes(from: Int8Array, first: Int, into: ByteArray, at: Int, count: Int) {
        if (count == 0) return
        withScopedMemoryAllocator { memory ->
            val start = memory.allocate(minOf(count, PIECE))
            var done = 0
            while (done < count) {
                val n = minOf(count - done, PIECE)
                intoMemory(from, first + done, start.address.toInt(), n)
                for (i in 0 until n) into[at + done + i] = (start + i).loadByte()
                done += n
            }
        }
    }

    /** [count] of [from], from [first], into the page's [into] from [at]. */
    private fun putBytes(from: ByteArray, first: Int, into: Int8Array, at: Int, count: Int) {
        if (count == 0) return
        withScopedMemoryAllocator { memory ->
            val start = memory.allocate(minOf(count, PIECE))
            var done = 0
            while (done < count) {
                val n = minOf(count - done, PIECE)
                for (i in 0 until n) (start + i).storeByte(from[first + done + i])
                fromMemory(into, at + done, start.address.toInt(), n)
                done += n
            }
        }
    }
}
