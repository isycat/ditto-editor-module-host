package toolkit.ui.spell

import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore

/** The names of the entries in the jar (a zip) at [jar]; a [FileProblem] where it cannot be read. */
internal expect suspend fun jarEntryNames(jar: FilePath, files: FileStore): List<String>

/**
 * The entry names a zip's central directory holds, read from the whole of its [bytes]: found through the end record,
 * which ends the file (with up to 64 KB of comment after it). Empty where [bytes] is no zip.
 */
internal fun zipEntryNames(bytes: ByteArray): List<String> {
    fun u16(at: Int) = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
    fun u32(at: Int) = u16(at).toLong() or (u16(at + 2).toLong() shl 16)
    var end = bytes.size - 22
    val lowest = maxOf(0, bytes.size - 22 - 0xFFFF)
    while (end >= lowest && u32(end) != 0x06054b50L) end--
    if (end < lowest) return emptyList()
    var at = u32(end + 16).toInt()
    val names = ArrayList<String>()
    // Entry by entry to the end record; a zip64's count does not fit the end record, so the signature says where they end.
    while (at >= 0 && at + 46 <= end && u32(at) == 0x02014b50L) {
        val length = u16(at + 28)
        if (at + 46 + length > bytes.size) break
        names += bytes.decodeToString(at + 46, at + 46 + length)
        at += 46 + length + u16(at + 30) + u16(at + 32)
    }
    return names
}
