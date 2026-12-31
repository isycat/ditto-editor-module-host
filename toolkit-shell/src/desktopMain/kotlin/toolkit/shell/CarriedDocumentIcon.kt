package toolkit.shell

import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.Product

/**
 * The document icon of a program that is one file on Windows. It has none beside it, and the one it carries lies in a directory
 * the next version replaces, so a copy is kept where it stays, in the directory every program shares
 * ([WindowsThumbnailer.directory]): `icons/<product>-doc.ico`.
 */
object CarriedDocumentIcon {
    /** The names a document icon has, beside a launcher called [stem], the likeliest first. */
    fun names(stem: String): List<String> = listOf("$stem-doc.ico", "${stem.lowercase()}-doc.ico", "${Product.id}-doc.ico", "document-icon.ico").distinct()

    /** Where the copy is kept. */
    fun place(directory: FilePath = WindowsThumbnailer.directory()): FilePath = directory.resolve("icons/${Product.id}-doc.ico")

    /** The icon in [program], the directory the program runs from, for a launcher called [stem]; null where it has none. */
    fun within(program: FilePath?, stem: String): FilePath? = program?.let { directory -> names(stem).map(directory::resolve).firstOrNull(::isFile) }

    /** The copy at [place], where there is one. */
    fun kept(place: FilePath): FilePath? = place.takeIf(::isFile)

    /** Keeps [icon] at [place]; whether that changed what was there. An icon that can't be written leaves what is there. */
    fun keep(icon: FilePath, place: FilePath): Boolean = runCatching {
        val bytes = Disk.read(icon)
        if (kept(place) != null && Disk.read(place).contentEquals(bytes)) return false
        Disk.write(place, bytes)
    }.isSuccess

    private fun isFile(file: FilePath) = Disk.kind(file) == FileKind.FILE
}
