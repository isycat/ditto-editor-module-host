package toolkit.ui.host

import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.linux.LinuxLibrary
import org.lwjgl.system.linux.X11
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.BYTE
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.SHORT
import toolkit.lwjgl.NativeFunction.Type.UINT
import toolkit.lwjgl.NativeFunction.Type.ULONG
import toolkit.lwjgl.NativeFunction.Type.VOID
import java.awt.event.KeyEvent
import java.util.concurrent.TimeUnit

/**
 * Linux's held chords ([SystemKeys]). On X11 a window manager keeps a chord by grabbing it on the root window, and only
 * one client may hold a grab: each chord is asked by grabbing it on a connection of this object's own and letting it go
 * at once, a grab refused (BadAccess) being one another client holds: the window manager, an input method or a hot key program, which X does not name. The request is checked through XCB
 * (xcb_request_check), whose errors come back to the caller, so Xlib's error handler, the process's and AWT's, never sees
 * one. A chord free is held a few microseconds, the length of one round trip.
 *
 * Under Wayland the compositor keeps its chords where no X client sees them; GNOME's, the usual desktop's, are read
 * from its settings (`gsettings`), on X11 too, where they name what the chord does.
 */
internal object X11Keys : SystemKeys {
    override fun held(chords: Collection<SystemChord>): Map<SystemChord, String> {
        val held = LinkedHashMap<SystemChord, String>()
        if (System.getenv("XDG_CURRENT_DESKTOP").orEmpty().split(':').any { it.equals("GNOME", ignoreCase = true) }) {
            val gnome = gnome()
            for (chord in chords) gnome[chord]?.let { held[chord] = it }
        }
        if (!System.getenv("DISPLAY").isNullOrEmpty()) grabbed(chords.filter { it !in held }).forEach { held[it] = "the desktop" }
        return held
    }

    /** Of [chords], those another X client grabs on the root window. */
    private fun grabbed(chords: List<SystemChord>): List<SystemChord> {
        if (chords.isEmpty()) return emptyList()
        val calls = runCatching { LwjglSetup.ensure(); Calls() }.getOrNull() ?: return emptyList()
        val display = X11.XOpenDisplay(null as CharSequence?)
        if (display == 0L) return emptyList()
        try {
            val connection = calls.connectionOf.call(display)
            val root = X11.XRootWindow(display, X11.XDefaultScreen(display))
            return chords.filter { chord ->
                val keysym = keysymOf(chord.key) ?: return@filter false
                val code = calls.keysymToKeycode.call(display, keysym) and 0xFF
                if (code == 0L) return@filter false
                val modifiers = (if (chord.shift) SHIFT_MASK else 0) or (if (chord.control) CONTROL_MASK else 0) or (if (chord.alt) MOD1_MASK else 0)
                val error = calls.requestCheck.call(connection, calls.grab.call(connection, 0, root, modifiers.toLong(), code, ASYNC, ASYNC))
                if (error != 0L) {
                    // xcb_generic_error_t: its error code after the response type.
                    val refused = MemoryUtil.memGetByte(error + 1).toInt() == BAD_ACCESS
                    calls.free.call(error)
                    refused
                } else {
                    val released = calls.requestCheck.call(connection, calls.ungrab.call(connection, code, root, modifiers.toLong()))
                    if (released != 0L) calls.free.call(released)
                    false
                }
            }
        } finally {
            X11.XCloseDisplay(display)
        }
    }

    private class Calls {
        private val xlib = X11.getLibrary()
        private val x11xcb = LinuxLibrary("libX11-xcb.so.1")
        private val xcb = LinuxLibrary("libxcb.so.1")

        private fun f(library: org.lwjgl.system.SharedLibrary, name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type): NativeFunction =
            NativeFunction(library.getFunctionAddress(name).also { check(it != 0L) { "${library.name} has no $name" } }, returns, *arguments)

        val keysymToKeycode = f(xlib, "XKeysymToKeycode", BYTE, POINTER, ULONG)
        val connectionOf = f(x11xcb, "XGetXCBConnection", POINTER, POINTER)

        // Each returns an xcb_void_cookie_t, one 32-bit sequence number, returned and passed as one.
        val grab = f(xcb, "xcb_grab_key_checked", UINT, POINTER, BYTE, UINT, SHORT, BYTE, BYTE, BYTE)
        val ungrab = f(xcb, "xcb_ungrab_key_checked", UINT, POINTER, BYTE, UINT, SHORT)
        val requestCheck = f(xcb, "xcb_request_check", POINTER, POINTER, UINT)
        val free = NativeFunction(LinuxLibrary("libc.so.6").getFunctionAddress("free"), VOID, POINTER)
    }

    private const val SHIFT_MASK = 1
    private const val CONTROL_MASK = 4
    private const val MOD1_MASK = 8
    private const val ASYNC = 1L
    private const val BAD_ACCESS = 10

    /** The X keysym of the AWT key [key], for the keys a program binds; null for another. */
    internal fun keysymOf(key: Int): Long? = when (key) {
        in KeyEvent.VK_A..KeyEvent.VK_Z -> (key - KeyEvent.VK_A + 'a'.code).toLong()
        in KeyEvent.VK_0..KeyEvent.VK_9, KeyEvent.VK_SPACE, KeyEvent.VK_COMMA, KeyEvent.VK_PERIOD, KeyEvent.VK_SLASH,
        KeyEvent.VK_SEMICOLON, KeyEvent.VK_EQUALS, KeyEvent.VK_MINUS, KeyEvent.VK_OPEN_BRACKET, KeyEvent.VK_CLOSE_BRACKET,
        KeyEvent.VK_BACK_SLASH -> key.toLong()
        in KeyEvent.VK_F1..KeyEvent.VK_F12 -> 0xFFBEL + (key - KeyEvent.VK_F1)
        else -> NAMED[key]
    }

    private val NAMED = mapOf(
        KeyEvent.VK_ESCAPE to 0xFF1BL, KeyEvent.VK_TAB to 0xFF09L, KeyEvent.VK_ENTER to 0xFF0DL, KeyEvent.VK_BACK_SPACE to 0xFF08L,
        KeyEvent.VK_DELETE to 0xFFFFL, KeyEvent.VK_INSERT to 0xFF63L, KeyEvent.VK_HOME to 0xFF50L, KeyEvent.VK_END to 0xFF57L,
        KeyEvent.VK_PAGE_UP to 0xFF55L, KeyEvent.VK_PAGE_DOWN to 0xFF56L, KeyEvent.VK_LEFT to 0xFF51L, KeyEvent.VK_UP to 0xFF52L,
        KeyEvent.VK_RIGHT to 0xFF53L, KeyEvent.VK_DOWN to 0xFF54L, KeyEvent.VK_BACK_QUOTE to 0x60L, KeyEvent.VK_QUOTE to 0x27L,
        KeyEvent.VK_PRINTSCREEN to 0xFF61L,
    )

    /** GNOME's window manager's chords, as its settings keep them, each with what it does. */
    private fun gnome(): Map<SystemChord, String> {
        val text = runCatching {
            val process = ProcessBuilder("gsettings", "list-recursively", "org.gnome.desktop.wm.keybindings").redirectErrorStream(true).start()
            process.outputStream.close()
            val out = process.inputStream.bufferedReader().readText()
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroy()
            if (process.exitValue() == 0) out else ""
        }.getOrDefault("")
        return gnomeChords(text)
    }

    /** The chords in `gsettings list-recursively`'s [text], each with what it does: "the window menu" for activate-window-menu. */
    internal fun gnomeChords(text: String): Map<SystemChord, String> {
        val chords = LinkedHashMap<SystemChord, String>()
        for (line in text.lines()) {
            val parts = line.trim().split(' ', limit = 3)
            if (parts.size < 3) continue
            val use = GNOME_USES[parts[1]] ?: parts[1].replace('-', ' ')
            for (accelerator in Regex("'([^']*)'").findAll(parts[2]).map { it.groupValues[1] }) {
                accelerator(accelerator)?.let { chords.putIfAbsent(it, use) }
            }
        }
        return chords
    }

    private val GNOME_USES = mapOf(
        "activate-window-menu" to "the window menu",
        "switch-input-source" to "the next input language",
        "switch-input-source-backward" to "the previous input language",
        "switch-applications" to "switching apps",
        "switch-windows" to "switching windows",
        "close" to "closing the window",
        "panel-run-dialog" to "the run dialog",
    )

    /** The chord a GTK accelerator such as `<Alt>space` names; null for one with Super, Hyper or Meta, which the toolkit never binds. */
    internal fun accelerator(text: String): SystemChord? {
        var rest = text
        var control = false
        var shift = false
        var alt = false
        while (rest.startsWith('<')) {
            val end = rest.indexOf('>').takeIf { it > 0 } ?: return null
            when (rest.substring(1, end).lowercase()) {
                "control", "ctrl", "primary" -> control = true
                "shift" -> shift = true
                "alt", "mod1" -> alt = true
                else -> return null
            }
            rest = rest.substring(end + 1)
        }
        val key = when {
            rest.length == 1 && rest[0].isLetterOrDigit() -> KeyEvent.getExtendedKeyCodeForChar(rest[0].code)
            rest.matches(Regex("F([1-9]|1[0-2])")) -> KeyEvent.VK_F1 + rest.substring(1).toInt() - 1
            else -> GTK_NAMES[rest.lowercase()] ?: return null
        }
        return SystemChord(key, control, shift, alt)
    }

    private val GTK_NAMES = mapOf(
        "space" to KeyEvent.VK_SPACE, "tab" to KeyEvent.VK_TAB, "escape" to KeyEvent.VK_ESCAPE, "return" to KeyEvent.VK_ENTER,
        "backspace" to KeyEvent.VK_BACK_SPACE, "delete" to KeyEvent.VK_DELETE, "home" to KeyEvent.VK_HOME, "end" to KeyEvent.VK_END,
        "page_up" to KeyEvent.VK_PAGE_UP, "page_down" to KeyEvent.VK_PAGE_DOWN, "left" to KeyEvent.VK_LEFT, "right" to KeyEvent.VK_RIGHT,
        "up" to KeyEvent.VK_UP, "down" to KeyEvent.VK_DOWN, "print" to KeyEvent.VK_PRINTSCREEN, "above_tab" to KeyEvent.VK_BACK_QUOTE,
        "grave" to KeyEvent.VK_BACK_QUOTE,
    )
}
