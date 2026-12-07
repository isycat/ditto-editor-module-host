package toolkit.ui.host

import toolkit.lwjgl.LwjglSetup
import org.lwjgl.system.JNI
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.windows.WindowsLibrary
import toolkit.shell.AppUserModel
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * A window's taskbar entry, for an app shipped as a single file (toolkit-single-native): Windows pins a window, and
 * starts it again from its jump list, by the program that runs it, which for a single-file app is the copy unpacked
 * into this version's directory, gone once a newer version replaces it. So each of the app's windows names the single
 * file itself, which the launcher passes in `TOOLKIT_SINGLE_FILE`: its relaunch command, icon and name (the window's
 * shell properties, `System.AppUserModel.*`), under the app's id, which the whole process claims as it starts
 * ([AppUserModel]), and clears them as it closes, as Windows asks.
 * Anything else (a build run from Gradle, a jpackage directory) keeps Windows' own entry.
 *
 * On Linux a window's class (WM_CLASS, [X11Class]) is what the desktop groups it by and matches to the app's desktop
 * entry (its StartupWMClass): each window takes the app's id, or its [group]'s, as it is made.
 */
object TaskbarEntry {
    /**
     * The single file this app was started by, where it was: named by its launcher, and only where that names this very
     * app (the jpackage launcher it unpacked is of the same name), as a program the app starts inherits the variable.
     */
    val program: String? get() = toolkit.shell.Launcher.singleFile

    /** The app's name as a window pinned from the taskbar shows it, as `moonshine plants`; the single file's name where null. */
    @Volatile
    var displayName: String? = null

    /**
     * Gives [window] its taskbar entry from when it opens until it closes: in a [group] of its own where one is given (a
     * plant editor window of the editor, apart from the editor's), which it cannot be pinned by, as nothing starts such a
     * window on its own; otherwise the single file as its relaunch command under the app's id, where the app is one.
     * Nothing away from Windows.
     */
    fun follow(window: Window, group: String? = null) {
        if (linux) return followOnX11(window, group ?: AppUserModel.id ?: return)
        if (!windows) return
        val entry = if (group != null) grouped(group) else {
            val program = program ?: return
            single(program, displayName ?: program.substringAfterLast('\\').substringBeforeLast('.'), AppUserModel.id ?: return)
        }
        window.addWindowListener(object : WindowAdapter() {
            override fun windowOpened(event: WindowEvent) = set(window, entry)

            // A close the app turned down (its unsaved work kept) leaves the window open: named again as it comes back.
            override fun windowActivated(event: WindowEvent) = set(window, entry)

            override fun windowClosing(event: WindowEvent) = clear(window)
        })
        if (window.isDisplayable) set(window, entry)
    }

    /** Gives [window] the X11 class [name] as AWT makes its native window, before it is shown. */
    private fun followOnX11(window: Window, name: String) {
        if (window.isDisplayable) {
            X11Class.set(window, name)
            return
        }
        window.addHierarchyListener { event ->
            if (event.changeFlags and java.awt.event.HierarchyEvent.DISPLAYABILITY_CHANGED.toLong() != 0L && window.isDisplayable) X11Class.set(window, name)
        }
    }

    /** Names [program], a single file named [name], as [window]'s taskbar entry, under the app's [id]. */
    internal fun name(window: Window, program: String, name: String, id: String) = set(window, single(program, name, id))

    /** Puts [window] in the taskbar [group], unpinnable. */
    internal fun group(window: Window, group: String) = set(window, grouped(group))

    private fun single(program: String, name: String, id: String): List<Pair<Int, Any?>> = listOf(
        RELAUNCH_COMMAND to "\"$program\"",
        RELAUNCH_ICON to "$program,0",
        RELAUNCH_NAME to name,
        // The id last: the relaunch properties apply to the window once it has one.
        ID to id,
    )

    private fun grouped(group: String): List<Pair<Int, Any?>> = listOf(PREVENT_PINNING to true, ID to group)

    internal fun clear(window: Window) = set(window, listOf(RELAUNCH_COMMAND, RELAUNCH_ICON, RELAUNCH_NAME, PREVENT_PINNING, ID).map { it to null })

    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")
    private val linux = System.getProperty("os.name").orEmpty().startsWith("Linux")

    // System.AppUserModel's properties: {9F4C2855-9F79-4B39-A8D0-E1D42DE1D5F3} and their numbers.
    internal const val RELAUNCH_COMMAND = 2
    internal const val RELAUNCH_ICON = 3
    internal const val RELAUNCH_NAME = 4
    internal const val ID = 5
    internal const val PREVENT_PINNING = 9
    private val APP_USER_MODEL = UUID.fromString("9F4C2855-9F79-4B39-A8D0-E1D42DE1D5F3")
    private val PROPERTY_STORE = UUID.fromString("886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99")
    private const val VT_LPWSTR: Short = 31
    private const val VT_BOOL: Short = 11

    private class Calls {
        init {
            LwjglSetup.ensure()
        }

        private val shell32 = WindowsLibrary("shell32")
        private val ole32 = WindowsLibrary("ole32")
        val propertyStoreForWindow = shell32.getFunctionAddress("SHGetPropertyStoreForWindow")
        val initialize = ole32.getFunctionAddress("CoInitializeEx")
        val uninitialize = ole32.getFunctionAddress("CoUninitialize")
        val clear = ole32.getFunctionAddress("PropVariantClear")
    }

    private val calls: Calls? by lazy { runCatching { Calls().takeIf { it.propertyStoreForWindow != 0L } }.getOrNull() }

    /** Writes [values] (number to text or a flag, or null to remove it) into [window]'s shell properties; nothing where Windows will not. */
    private fun set(window: Window, values: List<Pair<Int, Any?>>) {
        store(window) { stack, self, method ->
            for ((number, given) in values) {
                // A PROPVARIANT: its type, then a string's address or a VARIANT_BOOL; empty (VT_EMPTY) removes the value.
                val value = stack.calloc(24)
                when (given) {
                    is String -> value.putShort(0, VT_LPWSTR).putLong(8, MemoryUtil.memAddress(stack.UTF16(given)))
                    is Boolean -> value.putShort(0, VT_BOOL).putShort(8, (if (given) -1 else 0).toShort())
                    null -> Unit
                    else -> error("no shell property of ${given::class}")
                }
                JNI.callPPPI(self, MemoryUtil.memAddress(key(stack, number)), MemoryUtil.memAddress(value), method(6)) // SetValue
            }
            JNI.callPI(self, method(7)) // Commit
        }
    }

    /** The text or flag [window]'s shell property [number] holds, or null where it holds none. */
    internal fun read(window: Window, number: Int): Any? {
        var text: Any? = null
        store(window) { stack, self, method ->
            val value = stack.calloc(24)
            if (JNI.callPPPI(self, MemoryUtil.memAddress(key(stack, number)), MemoryUtil.memAddress(value), method(5)) == 0) { // GetValue
                when (value.getShort(0)) {
                    VT_LPWSTR -> text = MemoryUtil.memUTF16(value.getLong(8))
                    VT_BOOL -> text = value.getShort(8) != 0.toShort()
                }
                JNI.invokePI(MemoryUtil.memAddress(value), calls!!.clear)
            }
        }
        return text
    }

    /** Runs [use] on [window]'s shell property store, with its methods by their place in its table; nothing where Windows has none. */
    private fun store(window: Window, use: (MemoryStack, Long, (Int) -> Long) -> Unit) {
        val calls = calls ?: return
        val hwnd = runCatching { NativeWindow.of(window) }.getOrNull() ?: return
        // The property store is a COM object, used on this thread alone, in an apartment of its own where it had none.
        val initialized = JNI.invokePI(0L, COINIT_APARTMENTTHREADED, calls.initialize)
        try {
            MemoryStack.stackPush().use { stack ->
                val store = stack.mallocPointer(1)
                if (JNI.invokePPPI(hwnd, MemoryUtil.memAddress(guid(stack, PROPERTY_STORE)), MemoryUtil.memAddress(store), calls.propertyStoreForWindow) != 0) return
                val self = store.get(0)
                val table = MemoryUtil.memGetAddress(self)
                try {
                    use(stack, self) { index -> MemoryUtil.memGetAddress(table + index.toLong() * Long.SIZE_BYTES) }
                } finally {
                    JNI.callPI(self, MemoryUtil.memGetAddress(table + 2L * Long.SIZE_BYTES)) // Release
                }
            }
        } finally {
            // S_OK or S_FALSE: this call joined or made the apartment, and leaves it.
            if (initialized == 0 || initialized == 1) JNI.invokeV(calls.uninitialize)
        }
    }

    /** System.AppUserModel's property [number], as a PROPERTYKEY: the set's GUID, then the number. */
    private fun key(stack: MemoryStack, number: Int): ByteBuffer {
        val key = stack.calloc(20)
        MemoryUtil.memCopy(MemoryUtil.memAddress(guid(stack, APP_USER_MODEL)), MemoryUtil.memAddress(key), 16)
        key.putInt(16, number)
        return key
    }

    private const val COINIT_APARTMENTTHREADED = 0x2

    /** [id] as Windows lays a GUID out: three little-endian fields, then eight bytes. */
    private fun guid(stack: MemoryStack, id: UUID): ByteBuffer {
        val out = stack.malloc(16).order(ByteOrder.LITTLE_ENDIAN)
        val high = id.mostSignificantBits
        out.putInt(0, (high ushr 32).toInt()).putShort(4, (high ushr 16).toShort()).putShort(6, high.toShort())
        val low = id.leastSignificantBits
        for (i in 0 until 8) out.put(8 + i, (low ushr (56 - 8 * i)).toByte())
        return out
    }
}
