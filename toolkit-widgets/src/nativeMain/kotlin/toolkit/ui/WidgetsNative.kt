package toolkit.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.text.font.Font

/*
 * The widgets in a native program (macOS: Compose's own native target). Its interface draws in one window, as a page's
 * in one canvas: tips and popups are layers of it.
 */

internal actual val platformWidgets: WidgetPlatform = NativeWidgets

/** [InWindow], with the resize pointers the system draws where the native window shows them. */
private object NativeWidgets : WidgetPlatform by InWindow {
    override val acrossPointer: PointerIcon get() = acrossPointerIcon

    override val upDownPointer: PointerIcon get() = upDownPointerIcon

    override val scrollPointer: PointerIcon get() = scrollPointerIcon
}

/** The pointer over what drags across (left and right arrows). */
internal expect val acrossPointerIcon: PointerIcon

/** The pointer over what drags up and down. */
internal expect val upDownPointerIcon: PointerIcon

/** The pointer while autoscroll is on: arrows each way. */
internal expect val scrollPointerIcon: PointerIcon

/** A native window's scroll deltas are its wheel's notches already, a trackpad's fractions of one, as on the desktop JVM. */
actual fun PointerEvent.wheelNotches(): Offset {
    var sum = Offset.Zero
    for (change in changes) sum += change.scrollDelta
    return sum
}

/** Toolkit Symbols, as the native program read it from beside itself as it started ([useSymbolFont]). */
private var readSymbolFont: Font? = null

/** Gives the interface Toolkit Symbols' [bytes] (fonts/toolkit-symbols.ttf), which a native program reads from beside itself before its first frame. */
fun useSymbolFont(bytes: ByteArray) {
    readSymbolFont = androidx.compose.ui.text.platform.Font("Toolkit Symbols", bytes)
}

internal actual fun symbolFont(): Font? = readSymbolFont

/* Numbers as the desktop writes them, from the digits Kotlin/Native's Double.toString gives (DecimalText). */

private fun shortest(value: Double): String = value.toString()

internal actual fun fourFigures(value: Double): String = fourFiguresOf(value, ::shortest)

internal actual fun roundedPlain(value: Double, decimals: Int): String = roundedPlainOf(value, decimals, ::shortest)

internal actual fun threePlaces(value: Double): String = threePlacesOf(value, ::shortest)
