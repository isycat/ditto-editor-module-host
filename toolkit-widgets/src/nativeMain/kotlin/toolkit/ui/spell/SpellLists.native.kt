@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.spell

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.runBlocking
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.ZLIB_VERSION
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream
import toolkit.files.FileProblem
import toolkit.files.programDirectory
import toolkit.files.systemFiles

/** The word lists a program gave ([useSpellLists]), by name. */
private var given: Map<String, List<String>> = emptyMap()

/**
 * Gives the spell checking its word lists, by name as the JVM's jar holds them (`technical-words.txt`,
 * `vendor/cspell-words.txt.gz`, `vendor/typos.txt.gz`), each as its lines, unpacked. A list not given is read from
 * beside the program, where a native program carries the jar's `toolkit/ui/spell` as it does Toolkit Symbols.
 */
fun useSpellLists(lists: Map<String, List<String>>) {
    given = lists
}

internal actual fun spellList(name: String): List<String> = given[name] ?: beside(name)

/** The list [name] beside the program, unpacked where it is gzip's; empty where the program carries none. */
private fun beside(name: String): List<String> {
    val file = programDirectory()?.resolve("toolkit/ui/spell/$name") ?: return emptyList()
    val bytes = try {
        runBlocking { systemFiles.read(file) }
    } catch (_: FileProblem) {
        return emptyList()
    }
    val text = if (name.endsWith(".gz")) gunzip(bytes) ?: return emptyList() else bytes
    return text.decodeToString().lines().filter { it.isNotEmpty() }
}

/** [packed], a gzip file, unpacked by zlib; null where it is not one. */
private fun gunzip(packed: ByteArray): ByteArray? = memScoped {
    if (packed.isEmpty()) return null
    val stream = alloc<z_stream>()
    // 16 + 15 (MAX_WBITS, a macro cinterop leaves out): a gzip header and trailer around the deflate stream.
    if (inflateInit2_(stream.ptr, 16 + 15, ZLIB_VERSION, sizeOf<z_stream>().convert()) != Z_OK) return null
    val out = ArrayList<ByteArray>()
    var total = 0
    val chunk = ByteArray(256 * 1024)
    try {
        packed.usePinned { input ->
            stream.next_in = input.addressOf(0).reinterpret()
            stream.avail_in = packed.size.convert()
            while (true) {
                val result = chunk.usePinned { output ->
                    stream.next_out = output.addressOf(0).reinterpret()
                    stream.avail_out = chunk.size.convert()
                    inflate(stream.ptr, Z_NO_FLUSH)
                }
                val made = chunk.size - stream.avail_out.toInt()
                if (made > 0) {
                    out += chunk.copyOf(made)
                    total += made
                }
                if (result == Z_STREAM_END) break
                if (result != Z_OK) return null
            }
        }
    } finally {
        inflateEnd(stream.ptr)
    }
    val whole = ByteArray(total)
    var at = 0
    for (part in out) {
        part.copyInto(whole, at)
        at += part.size
    }
    whole
}
