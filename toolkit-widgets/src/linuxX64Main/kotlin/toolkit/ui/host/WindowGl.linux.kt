@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.host

import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.reinterpret

private fun <F : Function<*>> glx(name: String): CPointer<CFunction<F>> = checkNotNull(glFunction(name)) { "libGL has no $name" }.reinterpret()

private val display by lazy { glx<() -> COpaquePointer?>("glXGetCurrentDisplay") }
private val drawable by lazy { glx<() -> ULong>("glXGetCurrentDrawable") }
private val context by lazy { glx<() -> COpaquePointer?>("glXGetCurrentContext") }
private val make by lazy { glx<(COpaquePointer?, ULong, COpaquePointer?) -> Int>("glXMakeCurrent") }

internal actual fun currentGl() = GlCurrent(display(), drawable(), context())

internal actual fun makeCurrent(to: GlCurrent): Boolean {
    // With nothing current there is no display to name either: the one current now lets go of its own.
    val on = to.display ?: display() ?: return true
    return make(on, to.surface, to.context) != 0
}
