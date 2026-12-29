@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.host

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.DesktopNativeMainThread
import androidx.compose.ui.window.NativeWindow
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowGraphics
import androidx.compose.ui.window.runWindows
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import platform.posix.getenv
import kotlin.experimental.ExperimentalNativeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Two windows, each with an OpenGL context of its own: what one made is let go of in it, whichever drew last ([WindowGl]). */
class WindowGlTest {
    /** One of the two windows, and a texture made in its context as it drew. */
    private class Shown {
        var window: NativeWindow? = null
        var gl: WindowGl? = null
        var current: GlCurrent? = null
        var texture = 0u

        /** Whether its content, going as the window closes, still found the texture in its context. */
        var foundAsItWent: Boolean? = null
    }

    private class Goes(val shown: Shown) : Modifier.Node() {
        override fun onDetach() {
            shown.gl?.free { shown.foundAsItWent = isTexture(shown.texture) }
        }
    }

    private data class GoesElement(val shown: Shown) : ModifierNodeElement<Goes>() {
        override fun create() = Goes(shown)
        override fun update(node: Goes) {}
    }

    private fun open(shown: Shown) = Window("OpenGL", DpSize(200.dp, 150.dp)) {
        shown.window = window
        var frame by remember { mutableIntStateOf(0) }
        Box(
            Modifier.fillMaxSize().then(GoesElement(shown)).drawBehind {
                // Read here, so that each frame draws, until OpenGL does (Windows' first frames are the CPU's).
                check(frame >= 0)
                if (shown.gl == null) WindowGl.drawing()?.let {
                    shown.current = currentGl()
                    shown.texture = genTexture()
                    shown.gl = it
                }
            },
        )
        LaunchedEffect(Unit) { while (shown.gl == null) withFrameNanos { frame++ } }
    }

    @Test
    fun whatAWindowMadeIsLetGoOfInItsOwnContext() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        val one = Shown()
        val other = Shown()
        var failure: Throwable? = null
        // Also where the processor plays the graphics card and would draw the windows itself.
        WindowGraphics.need()
        open(one)
        open(other)
        CoroutineScope(DesktopNativeMainThread.dispatcher).launch {
            try {
                assertTrue(withTimeoutOrNull(30_000) { while (one.gl == null || other.gl == null) delay(5) } != null, "both drew by OpenGL in 30 s")
                // The very case: each has a texture of the same name, another in each.
                assertEquals(one.texture, other.texture)
                assertTrue(makeCurrent(other.current!!))
                one.gl!!.free { delete(one.texture) }
                assertEquals(other.current, currentGl(), "the context current before is again")
                assertTrue(isTexture(other.texture), "the other window's stays")
                assertTrue(makeCurrent(one.current!!))
                assertFalse(isTexture(one.texture), "its own went")
                // The other closes while this one's is current.
                other.window!!.close()
                assertEquals(true, other.foundAsItWent, "a closing window's content lets go in its own context")
            } catch (thrown: Throwable) {
                failure = thrown
            } finally {
                one.window?.close()
                other.window?.close()
            }
        }
        runWindows()
        failure?.let { throw it }
    }

    private companion object {
        /** On Linux the build's display is its own; on Windows a run says so. */
        @OptIn(ExperimentalNativeApi::class)
        fun mayOpenWindows() = Platform.osFamily == OsFamily.LINUX || getenv("TOOLKIT_PRIVATE_DISPLAY")?.toKString() == "1"

        fun <F : Function<*>> gl(name: String): CPointer<CFunction<F>> = checkNotNull(glFunction(name)).reinterpret()

        fun genTexture(): UInt = memScoped {
            val name = alloc<UIntVar>()
            gl<(Int, CPointer<UIntVar>) -> Unit>("glGenTextures")(1, name.ptr)
            // A name is a texture's once it was bound.
            gl<(UInt, UInt) -> Unit>("glBindTexture")(GL_TEXTURE_2D, name.value)
            gl<(UInt, UInt) -> Unit>("glBindTexture")(GL_TEXTURE_2D, 0u)
            name.value
        }

        fun isTexture(name: UInt) = gl<(UInt) -> UByte>("glIsTexture")(name) != 0.toUByte()

        fun delete(texture: UInt) = memScoped {
            val name = alloc<UIntVar>().apply { value = texture }
            gl<(Int, CPointer<UIntVar>) -> Unit>("glDeleteTextures")(1, name.ptr)
        }
    }
}
