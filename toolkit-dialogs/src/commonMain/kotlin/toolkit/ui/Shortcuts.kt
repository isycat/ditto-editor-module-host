package toolkit.ui

import toolkit.files.BrowsedFile
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.shownSeparator

/** Where a shortcut leads, and whether that was a [directory] when the shortcut was made. */
internal class Shortcut(val target: FilePath, val directory: Boolean)

/**
 * The files that only say where another one is: a `.lnk` on Windows, on a Mac an alias the Finder made. The systems' own
 * dialogs follow them, as the picker does. Links the file system itself follows are no such files, on any system.
 *
 * Only the shortcut is read, never what it leads to: that may be on a network share that answers after half a minute or
 * not at all, and a directory is listed with every shortcut in it.
 */
internal object Shortcuts {
    private const val ENDING = ".lnk"

    /** Far more than any holds, so that a file merely called so is not read whole. */
    private const val LARGEST = 1L shl 20

    /** How many shortcuts are followed one after another. */
    private const val MOST = 8

    private val windows get() = shownSeparator == "\\"

    /** Whether the file called [name] is a shortcut by its ending, which Windows itself never shows. */
    fun isNamed(name: String): Boolean = windows && name.length > ENDING.length && name.endsWith(ENDING, ignoreCase = true)

    /** [name] as the person knows it: without a shortcut's ending. */
    fun shownName(name: String): String = if (isNamed(name)) name.dropLast(ENDING.length) else name

    /** Where [file] leads; null where it is no shortcut, or one to what is no file (a printer, the control panel). */
    fun of(file: BrowsedFile): Shortcut? = if (file.isDirectory || file.size !in 1..LARGEST) null else of(file.path)

    /** Where [file] leads in the end: a shortcut to a shortcut is followed, and one that only goes round leads nowhere. */
    fun of(file: FilePath): Shortcut? {
        var last = step(file) ?: return null
        repeat(MOST) {
            // A share is not asked, as it may not answer.
            last = (if (isOnShare(last.target)) null else step(last.target)) ?: return last
        }
        return null
    }

    private fun step(file: FilePath): Shortcut? = runCatching {
        when {
            windows -> if (isNamed(file.name)) link(Disk.read(file), file) else null
            ShortcutSystem.isAlias(file) -> alias(Disk.read(file))
            else -> null
        }
    }.getOrNull()

    private fun isOnShare(path: FilePath) = path.root.startsWith("//")

    /** A Windows shell link ([MS-SHLLINK]) at [file], from its [bytes]. */
    internal fun link(bytes: ByteArray, file: FilePath): Shortcut? {
        if (bytes.int(0) != 0x4C || bytes.int(4) != 0x00021401) return null
        val flags = bytes.int(20)
        val attributes = bytes.int(24)
        fun has(flag: Int) = flags and flag != 0
        var at = 0x4C
        // The shell's own list of items, of which the path is told below too.
        if (has(0x1)) at += 2 + bytes.short(at)
        var known: String? = null
        if (has(0x2)) {
            if (!has(0x100)) known = linkInfo(bytes.copyOfRange(at, at + bytes.int(at)))
            at += bytes.int(at)
        }
        // Its description, its path from the shortcut, its working directory, arguments and icon, each where it has one.
        val unicode = has(0x80)
        var relative: String? = null
        for (flag in listOf(0x4, 0x8, 0x10, 0x20, 0x40)) if (has(flag)) {
            val length = bytes.short(at) * if (unicode) 2 else 1
            at += 2
            if (flag == 0x8) relative = if (unicode) bytes.wide(at, at + length) else ShortcutSystem.letters(bytes.copyOfRange(at, at + length))
            at += length
        }
        // A path by the environment's variables, which holds where the drive or the person's name is another.
        var variable: String? = null
        while (at + 8 <= bytes.size && bytes.int(at) >= 8) {
            if (bytes.int(at + 4) == ENVIRONMENT) variable = bytes.wide(at + 8 + 260, at + 8 + 260 + 520).ifEmpty { null }
            at += bytes.int(at)
        }
        val target = variable?.let(ShortcutSystem::expanded)?.takeIf { '%' !in it }?.let(FilePath::of)?.takeIf { it.isAbsolute }
            ?: known?.let(FilePath::of)?.takeIf { it.isAbsolute }
            ?: relative?.let { file.parent?.resolve(FilePath.of(it)) }
            ?: return null
        // Some installers leave the attributes out. A share is not asked, as it may not answer.
        val directory = if (attributes != 0) attributes and 0x10 != 0 else !isOnShare(target) && Disk.kind(target) == FileKind.DIRECTORY
        return Shortcut(target, directory)
    }

    /** The path in a link's LinkInfo: on a drive of the computer's, or else on a share. */
    private fun linkInfo(info: ByteArray): String? {
        val flags = info.int(8)
        val wide = info.int(4) >= 0x24
        fun text(at: Int, wideAt: Int): String =
            if (wide && info.int(wideAt) != 0) info.wide(info.int(wideAt), info.size) else if (info.int(at) != 0) ShortcutSystem.letters(info.ended(info.int(at))) else ""
        val rest = text(24, 32)
        if (flags and 0x1 != 0) return text(16, 28) + rest
        if (flags and 0x2 == 0) return null
        val share = info.copyOfRange(info.int(20), info.size)
        val name = if (share.int(8) > 0x14) share.wide(share.int(20), share.size) else ShortcutSystem.letters(share.ended(share.int(8)))
        return if (rest.isEmpty()) name else "$name\\$rest"
    }

    /** A Mac's alias, which holds a bookmark: a table of items, each of them a length, a type and what it holds. */
    internal fun alias(bytes: ByteArray): Shortcut? {
        if (bytes.int(0) != BOOK) return null
        // An alias file has a longer head than a bookmark a program keeps.
        val base = if (bytes.int(8) == MARK) bytes.int(16) else bytes.int(12)
        var names: List<String>? = null
        var directory = false
        var table = bytes.int(base)
        // Never round and round in one that is broken.
        repeat(16) {
            if (table == 0) return@repeat
            val at = base + table
            for (i in 0 until bytes.int(at + 16)) {
                val entry = at + 20 + 12 * i
                val item = base + bytes.int(entry + 4)
                when (bytes.int(entry)) {
                    PATH -> names = List(bytes.int(item) / 4) { name ->
                        val part = base + bytes.int(item + 8 + 4 * name)
                        bytes.decodeToString(part + 8, part + 8 + bytes.int(part))
                    }
                    PROPERTIES -> directory = bytes.int(item + 8) and 0x2 != 0
                }
            }
            table = bytes.int(at + 12)
        }
        return names?.let { Shortcut(FilePath.of("/" + it.joinToString("/")), directory) }
    }

    private const val ENVIRONMENT = 0xA0000001.toInt()
    private const val BOOK = 0x6B6F6F62
    private const val MARK = 0x6B72616D
    private const val PATH = 0x1004
    private const val PROPERTIES = 0x1010

    private fun ByteArray.short(at: Int): Int = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)

    private fun ByteArray.int(at: Int): Int = short(at) or (short(at + 2) shl 16)

    /** The two-byte letters from [from] to the first 0, or [to]. */
    private fun ByteArray.wide(from: Int, to: Int): String = buildString {
        var at = from
        while (at + 1 < to) {
            val letter = short(at)
            if (letter == 0) break
            append(letter.toChar())
            at += 2
        }
    }

    /** The bytes from [from] to the first 0. */
    private fun ByteArray.ended(from: Int): ByteArray {
        var to = from
        while (to < size && this[to] != 0.toByte()) to++
        return copyOfRange(from, to)
    }
}

/** What reading a shortcut asks of the system it runs on. */
internal expect object ShortcutSystem {
    /** Whether the Finder marks [file] as an alias; false anywhere but on a Mac. */
    fun isAlias(file: FilePath): Boolean

    /** One-byte [letters] as this computer's Windows reads them, in its own code page. */
    fun letters(letters: ByteArray): String

    /** [path] with what `%USERPROFILE%` and its like stand for; what the environment has no value for stays. */
    fun expanded(path: String): String
}
