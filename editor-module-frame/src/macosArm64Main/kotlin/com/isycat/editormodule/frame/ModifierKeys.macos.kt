// Compose gives a window's scene to itself alone. Were it gone, this would not compile.
@file:Suppress("INVISIBLE_REFERENCE")
@file:OptIn(InternalComposeUiApi::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.scene.LocalComposeScene
import platform.AppKit.NSEvent
import platform.AppKit.NSEventMaskFlagsChanged
import platform.AppKit.NSEventModifierFlagCommand
import platform.AppKit.NSEventModifierFlagControl
import platform.AppKit.NSEventModifierFlagOption
import platform.AppKit.NSEventModifierFlagShift

/**
 * AppKit tells of them apart from the other keys (flagsChanged:), which Compose's window does not take: they are heard as
 * they come to the program, and given to the scene as keys going down and up, as compose-kmp's window gives them.
 */
@Composable
internal actual fun TellsModifierKeys(parent: () -> Long) {
    val scene = LocalComposeScene.current ?: return
    DisposableEffect(scene) {
        val monitor = NSEvent.addLocalMonitorForEventsMatchingMask(NSEventMaskFlagsChanged) { event ->
            val side = event?.let { SIDES[it.keyCode.toInt()] }
            // While the program's own checks drive it, the keys are theirs.
            if (event != null && side != null && !StagedHand.on && parent().let { it != 0L && MacPointer.window(it) == event.window }) {
                val flags = event.modifierFlags
                fun has(flag: ULong) = flags and flag != 0uL
                scene.sendKeyEvent(
                    KeyEvent(
                        side.key, if (side.held(flags)) KeyEventType.KeyDown else KeyEventType.KeyUp, codePoint = 0,
                        isCtrlPressed = has(NSEventModifierFlagControl), isMetaPressed = has(NSEventModifierFlagCommand),
                        isAltPressed = has(NSEventModifierFlagOption), isShiftPressed = has(NSEventModifierFlagShift),
                        nativeEvent = event,
                    ),
                )
            }
            event
        }
        onDispose { monitor?.let(NSEvent::removeMonitor) }
    }
}

/**
 * A modifier key of one side of the keyboard, the flag that says it is held (IOKit's NX_DEVICE…KEYMASK), the other side's,
 * and the flag of both. A key that no keyboard sent, as over a shared screen, may say no side: the flag of both tells of it then.
 */
private class Side(val key: Key, private val own: ULong, private val other: ULong, private val both: ULong) {
    fun held(flags: ULong): Boolean = flags and own != 0uL || (flags and other == 0uL && flags and both != 0uL)
}

/** By their key codes (Carbon's kVK_…). */
private val SIDES: Map<Int, Side> = mapOf(
    56 to Side(Key.ShiftLeft, 0x2uL, 0x4uL, NSEventModifierFlagShift), 60 to Side(Key.ShiftRight, 0x4uL, 0x2uL, NSEventModifierFlagShift),
    59 to Side(Key.CtrlLeft, 0x1uL, 0x2000uL, NSEventModifierFlagControl), 62 to Side(Key.CtrlRight, 0x2000uL, 0x1uL, NSEventModifierFlagControl),
    58 to Side(Key.AltLeft, 0x20uL, 0x40uL, NSEventModifierFlagOption), 61 to Side(Key.AltRight, 0x40uL, 0x20uL, NSEventModifierFlagOption),
    55 to Side(Key.MetaLeft, 0x8uL, 0x10uL, NSEventModifierFlagCommand), 54 to Side(Key.MetaRight, 0x10uL, 0x8uL, NSEventModifierFlagCommand),
)
