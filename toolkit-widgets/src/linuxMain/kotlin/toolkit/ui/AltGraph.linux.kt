@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltGraphPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.posix.RTLD_LOCAL
import platform.posix.RTLD_NOW
import platform.posix.dlopen
import platform.posix.dlsym

// As compose-native's window read the keyboard's modifiers as the key went down or up. X11 says what was held before a
// key, so AltGr's own press says nothing of it, and Compose names it as the right Alt: the keyboard itself is asked then.
actual val KeyEvent.isAltGraph: Boolean
    get() = isAltGraphPressed || key == Key.AltRight && type == KeyEventType.KeyDown && KeyboardNow.altHeld() == false

/** The keyboard as it stands, over a connection to the X server of its own, made as it is first asked. */
private object KeyboardNow {
    private val library: COpaquePointer? by lazy { dlopen("libX11.so.6", RTLD_NOW or RTLD_LOCAL) }

    private val display: COpaquePointer? by lazy {
        named<(CPointer<ByteVar>?) -> COpaquePointer?>("XOpenDisplay")?.invoke(null)
    }

    private fun <T : Function<*>> named(name: String): CPointer<CFunction<T>>? = library?.let { dlsym(it, name) }?.reinterpret()

    /** Whether a key that is Alt is held (Mod1); null where the server does not say. */
    fun altHeld(): Boolean? = memScoped {
        val display = display ?: return null
        val root = named<(COpaquePointer?) -> ULong>("XDefaultRootWindow")?.invoke(display) ?: return null
        val query = named<(COpaquePointer?, ULong, CPointer<ULongVar>?, CPointer<ULongVar>?, CPointer<IntVar>?, CPointer<IntVar>?, CPointer<IntVar>?, CPointer<IntVar>?, CPointer<UIntVar>?) -> Int>("XQueryPointer") ?: return null
        val top = alloc<ULongVar>()
        val child = alloc<ULongVar>()
        val at = List(4) { alloc<IntVar>() }
        val held = alloc<UIntVar>()
        query(display, root, top.ptr, child.ptr, at[0].ptr, at[1].ptr, at[2].ptr, at[3].ptr, held.ptr)
        held.value and MOD1 != 0u
    }

    private const val MOD1 = 8u
}
