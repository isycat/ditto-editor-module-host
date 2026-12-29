package toolkit.ui

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.macosx.MacOSXLibrary
import toolkit.files.FilePath
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type
import java.nio.charset.Charset

internal actual object ShortcutSystem {
    private val mac = System.getProperty("os.name").startsWith("Mac")

    /** Windows' own code page, whatever the JVM's default is. */
    private val page: Charset = runCatching { Charset.forName(System.getProperty("sun.jnu.encoding")) }.getOrDefault(Charset.defaultCharset())
    private val variable = Regex("%([^%]+)%")

    /** getxattr, as Java's own view of a file's attributes on a Mac has only those that Java itself wrote. */
    private val attribute by lazy { NativeFunction(MacOSXLibrary.create("/usr/lib/libSystem.B.dylib").getFunctionAddress("getxattr"), Type.LONG, Type.POINTER, Type.POINTER, Type.POINTER, Type.ULONG, Type.UINT, Type.INT) }

    actual fun isAlias(file: FilePath): Boolean = mac && MemoryStack.stackPush().use { stack ->
        val info = stack.calloc(32)
        val got = attribute.call(MemoryUtil.memAddress(stack.UTF8(file.text)), MemoryUtil.memAddress(stack.ASCII("com.apple.FinderInfo")), MemoryUtil.memAddress(info), 32, 0, 0)
        got > 8 && info[8].toInt() and 0x80 != 0
    }

    actual fun letters(letters: ByteArray): String = String(letters, page)

    actual fun expanded(path: String): String = variable.replace(path) { System.getenv(it.groupValues[1]) ?: it.value }
}
