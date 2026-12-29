package toolkit.ui

import toolkit.files.FilePath
import toolkit.files.path
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.attribute.UserDefinedFileAttributeView

internal actual object ShortcutSystem {
    private const val FINDER = "com.apple.FinderInfo"
    private val mac = System.getProperty("os.name").startsWith("Mac")

    /** Windows' own code page, whatever the JVM's default is. */
    private val page: Charset = runCatching { Charset.forName(System.getProperty("sun.jnu.encoding")) }.getOrDefault(Charset.defaultCharset())
    private val variable = Regex("%([^%]+)%")

    actual fun isAlias(file: FilePath): Boolean {
        if (!mac) return false
        val view = Files.getFileAttributeView(file.path, UserDefinedFileAttributeView::class.java) ?: return false
        if (FINDER !in view.list()) return false
        val info = ByteBuffer.allocate(view.size(FINDER))
        view.read(FINDER, info)
        return info.position() > 8 && info[8].toInt() and 0x80 != 0
    }

    actual fun letters(letters: ByteArray): String = String(letters, page)

    actual fun expanded(path: String): String = variable.replace(path) { System.getenv(it.groupValues[1]) ?: it.value }
}
