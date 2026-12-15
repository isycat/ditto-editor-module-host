package toolkit.files

/** The names of a zip's entries, from its central directory, without reading or unpacking what they hold. */
object ZipEntries {
    /**
     * The entry names of the zip at [zip], reading its end (the end record, with up to 64 KB of comment after it) and
     * its central directory alone, however large the zip; empty where it is no zip. A [FileProblem] where it can't be read.
     */
    suspend fun names(zip: FilePath, files: FileStore): List<String> {
        val size = files.size(zip) ?: throw FileProblem("No file at $zip")
        val tailFrom = maxOf(0L, size - END_RECORD - MAX_COMMENT)
        val tail = files.read(zip, tailFrom, (size - tailFrom).toInt())
        val end = endRecord(tail) ?: return emptyList()
        val directoryFrom = u32(tail, end + 16)
        val directorySize = u32(tail, end + 12)
        if (directoryFrom + directorySize > size) return emptyList()
        return entries(files.read(zip, directoryFrom, directorySize.toInt()), 0, directorySize.toInt())
    }

    /** The entry names of the zip whose whole is [bytes]; empty where it is no zip. */
    fun names(bytes: ByteArray): List<String> {
        val end = endRecord(bytes) ?: return emptyList()
        return entries(bytes, u32(bytes, end + 16).toInt(), end)
    }

    // The end of central directory record, found from the end back (a comment of up to 64 KB may follow it).
    private fun endRecord(bytes: ByteArray): Int? {
        var end = bytes.size - END_RECORD
        val lowest = maxOf(0, bytes.size - END_RECORD - MAX_COMMENT)
        while (end >= lowest && u32(bytes, end) != 0x06054b50L) end--
        return end.takeIf { it >= lowest }
    }

    // Entry by entry from [from] to [until]; a zip64's count does not fit the end record, so the signature says where they end.
    private fun entries(bytes: ByteArray, from: Int, until: Int): List<String> {
        var at = from
        val names = ArrayList<String>()
        while (at >= 0 && at + 46 <= until && u32(bytes, at) == 0x02014b50L) {
            val length = u16(bytes, at + 28)
            if (at + 46 + length > bytes.size) break
            names += bytes.decodeToString(at + 46, at + 46 + length)
            at += 46 + length + u16(bytes, at + 30) + u16(bytes, at + 32)
        }
        return names
    }

    private fun u16(bytes: ByteArray, at: Int) = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
    private fun u32(bytes: ByteArray, at: Int) = u16(bytes, at).toLong() or (u16(bytes, at + 2).toLong() shl 16)

    private const val END_RECORD = 22
    private const val MAX_COMMENT = 0xFFFF
}
