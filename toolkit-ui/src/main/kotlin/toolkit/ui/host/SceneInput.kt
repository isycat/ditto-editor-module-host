@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)

package toolkit.ui.host

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import java.awt.Cursor
import java.awt.Toolkit
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent

/** AWT's input as Compose takes it, as Compose's own windows hand it over. */
internal object SceneInput {
    fun type(e: MouseEvent): PointerEventType = when (e.id) {
        MouseEvent.MOUSE_PRESSED -> PointerEventType.Press
        MouseEvent.MOUSE_RELEASED -> PointerEventType.Release
        MouseEvent.MOUSE_MOVED, MouseEvent.MOUSE_DRAGGED -> PointerEventType.Move
        MouseEvent.MOUSE_ENTERED -> PointerEventType.Enter
        MouseEvent.MOUSE_EXITED -> PointerEventType.Exit
        MouseEvent.MOUSE_WHEEL -> PointerEventType.Scroll
        else -> PointerEventType.Unknown
    }

    /** The buttons held, counting the one a press is for, which some touchpads leave out of the modifiers. */
    fun buttons(e: MouseEvent): PointerButtons {
        val held = e.modifiersEx
        fun down(mask: Int, button: Int) = held and mask != 0 || e.id == MouseEvent.MOUSE_PRESSED && e.button == button
        return PointerButtons(
            isPrimaryPressed = down(MouseEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1),
            isSecondaryPressed = down(MouseEvent.BUTTON3_DOWN_MASK, MouseEvent.BUTTON3),
            isTertiaryPressed = down(MouseEvent.BUTTON2_DOWN_MASK, MouseEvent.BUTTON2),
            isBackPressed = down(MouseEvent.getMaskForButton(4), 4),
            isForwardPressed = down(MouseEvent.getMaskForButton(5), 5),
        )
    }

    /** The button a press or release is for; null for a move. */
    fun button(e: MouseEvent): PointerButton? = when (e.button) {
        MouseEvent.NOBUTTON -> null
        MouseEvent.BUTTON2 -> PointerButton.Tertiary
        MouseEvent.BUTTON3 -> PointerButton.Secondary
        else -> PointerButton(e.button - 1)
    }

    /** A wheel's turn, in its notches: sideways with Shift held. */
    fun scroll(e: MouseEvent): Offset {
        if (e !is MouseWheelEvent) return Offset.Zero
        val amount = e.preciseWheelRotation.toFloat()
        return if (e.isShiftDown) Offset(amount, 0f) else Offset(0f, amount)
    }

    fun modifiers(e: InputEvent): PointerKeyboardModifiers {
        val held = e.modifiersEx
        return PointerKeyboardModifiers(
            isCtrlPressed = held and InputEvent.CTRL_DOWN_MASK != 0,
            isMetaPressed = held and InputEvent.META_DOWN_MASK != 0,
            isAltPressed = held and InputEvent.ALT_DOWN_MASK != 0,
            isShiftPressed = held and InputEvent.SHIFT_DOWN_MASK != 0,
            isAltGraphPressed = held and InputEvent.ALT_GRAPH_DOWN_MASK != 0,
            isCapsLockOn = locked(KeyEvent.VK_CAPS_LOCK),
            isScrollLockOn = locked(KeyEvent.VK_SCROLL_LOCK),
            isNumLockOn = locked(KeyEvent.VK_NUM_LOCK),
        )
    }

    private fun locked(key: Int) = runCatching { Toolkit.getDefaultToolkit().getLockingKeyState(key) }.getOrDefault(false)

    /** A key as Compose names it ([composeKeyEvent]). */
    fun key(e: KeyEvent): androidx.compose.ui.input.key.KeyEvent = composeKeyEvent(e)

    /** The AWT cursor [icon] stands for: Compose's own shapes and the toolkit's ([PointerShapes]); else the arrow. */
    fun cursor(icon: PointerIcon): Cursor = PointerShapes.cursorOf(icon)
}

/**
 * An AWT key event as Compose's key event, for what hears AWT's keys and hands them to Compose's key handling: a key
 * AWT places nowhere stands where most keys do, the character a key makes travels with its press as well as with its
 * typed event, as text fields read it, and the AWT event goes with it ([androidx.compose.ui.awt.awtEventOrNull]).
 */
fun composeKeyEvent(e: KeyEvent): androidx.compose.ui.input.key.KeyEvent {
    val location = if (e.keyLocation == KeyEvent.KEY_LOCATION_UNKNOWN) KeyEvent.KEY_LOCATION_STANDARD else e.keyLocation
    val type = when (e.id) {
        KeyEvent.KEY_PRESSED -> KeyEventType.KeyDown
        KeyEvent.KEY_RELEASED -> KeyEventType.KeyUp
        else -> KeyEventType.Unknown
    }
    return androidx.compose.ui.input.key.KeyEvent(
        Key(e.keyCode, location), type, e.keyChar.code,
        isCtrlPressed = e.isControlDown, isMetaPressed = e.isMetaDown, isAltPressed = e.isAltDown, isShiftPressed = e.isShiftDown,
        nativeEvent = e,
    )
}
