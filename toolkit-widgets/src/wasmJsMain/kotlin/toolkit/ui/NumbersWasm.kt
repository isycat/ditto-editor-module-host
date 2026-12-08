@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package toolkit.ui

/* Numbers as the desktop writes them, from the digits JavaScript's String(x) gives (DecimalText). */

@JsFun("(x) => String(x)")
private external fun shortest(value: Double): String

internal actual fun fourFigures(value: Double): String = fourFiguresOf(value, ::shortest)

internal actual fun roundedPlain(value: Double, decimals: Int): String = roundedPlainOf(value, decimals, ::shortest)

internal actual fun threePlaces(value: Double): String = threePlacesOf(value, ::shortest)
