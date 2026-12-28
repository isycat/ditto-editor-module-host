@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.interpretObjCPointerOrNull
import kotlinx.cinterop.toCPointer
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import platform.AppKit.NSEvent
import platform.AppKit.NSResponder
import platform.AppKit.NSView

/** Compose's view hands a key that nothing in it used on to the next that hears keys: one is put between it and its window. */
@Composable
internal actual fun ClosesPopupsOnEscape(parent: () -> Long) {
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher ?: return
    LaunchedEffect(dispatcher) {
        // Given just after its content is first composed.
        while (parent() == 0L) delay(1)
        val view = interpretObjCPointerOrNull<NSView>(checkNotNull(parent().toCPointer<ByteVar>()).rawValue) ?: return@LaunchedEffect
        val back = GoesBack()
        dispatcher.addInput(back)
        // AppKit holds the next one weakly: this effect holds it.
        val hears = HearsEscape(back)
        hears.nextResponder = view.nextResponder
        view.nextResponder = hears
        try {
            awaitCancellation()
        } finally {
            if (view.nextResponder === hears) view.nextResponder = hears.nextResponder
            dispatcher.removeInput(back)
        }
    }
}

private class GoesBack : NavigationEventInput() {
    private var heard = false

    override fun onHasEnabledHandlersChanged(hasEnabledHandlers: Boolean) {
        heard = hasEnabledHandlers
    }

    /** Whether something went back. */
    fun goes(): Boolean = heard.also { if (it) dispatchOnBackCompleted() }
}

private class HearsEscape(private val back: GoesBack) : NSResponder() {
    override fun keyDown(event: NSEvent) {
        if (event.keyCode.toInt() != ESCAPE || !back.goes()) super.keyDown(event)
    }
}

/** Escape's place on Apple's keyboards (kVK_Escape). */
private const val ESCAPE = 0x35
