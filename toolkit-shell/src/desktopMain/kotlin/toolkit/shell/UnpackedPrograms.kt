package toolkit.shell

import toolkit.files.Disk
import toolkit.files.FilePath

/** Which single file (toolkit.packaging.SingleFile) unpacked a program: each unpacks into a directory with its own key in the name, `apps/<name>-<key>`. */
object UnpackedPrograms {
    /** Whether [program] runs from the directory the single file [single] unpacks, whatever name the person gave that file. */
    fun isOf(program: FilePath, single: FilePath): Boolean {
        val key = keyOf(single) ?: return false
        return program.parent?.names.orEmpty().any { it.endsWith("-$key") }
    }

    /** Whether [program] runs from a directory some single file unpacked. */
    fun isUnpacked(program: FilePath): Boolean = program.parent?.names.orEmpty().zipWithNext().any { (apps, version) -> apps == "apps" && VERSION.matches(version) }

    /** The key in [file]'s trailer; null where it is no single-file program, or can't be read. */
    private fun keyOf(file: FilePath): String? = runCatching {
        val size = Disk.size(file)?.takeIf { it >= TRAILER } ?: return null
        val trailer = Disk.read(file, size - TRAILER, TRAILER).decodeToString()
        trailer.substring(KEY_AT, KEY_AT + KEY).takeIf { trailer.startsWith("MSSINGLE") && HEX.matches(it) }
    }.getOrNull()

    private const val TRAILER = 64
    private const val KEY_AT = 24
    private const val KEY = 32
    private val HEX = Regex("[0-9a-f]{$KEY}")
    private val VERSION = Regex(".+-[0-9a-f]{$KEY}")
}
