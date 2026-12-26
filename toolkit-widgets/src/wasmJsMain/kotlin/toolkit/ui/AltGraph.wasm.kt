// Compose keeps the browser's own event to itself. Were it gone, this would not compile.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package toolkit.ui

import androidx.compose.ui.input.key.InternalKeyEvent
import androidx.compose.ui.input.key.KeyEvent

// As the browser's event says: AltGr's own press by its name, as Compose names it as the right Alt, and a key pressed with
// it by the modifiers held. A Mac has no AltGr, though a browser there may say so of Option.
actual val KeyEvent.isAltGraph: Boolean
    get() = ((nativeKeyEvent as? InternalKeyEvent)?.nativeEvent as? org.w3c.dom.events.KeyboardEvent)?.let(::saysAltGraph) == true

private fun saysAltGraph(event: org.w3c.dom.events.KeyboardEvent): Boolean =
    js("!navigator.platform.startsWith('Mac') && (event.key === 'AltGraph' || event.getModifierState('AltGraph'))")
