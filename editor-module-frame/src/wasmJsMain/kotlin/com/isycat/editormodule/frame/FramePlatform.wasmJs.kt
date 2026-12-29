package com.isycat.editormodule.frame

import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import com.isycat.editormodule.CarryTarget

internal actual fun timeOfDay(millis: Long): String = localTime(millis.toDouble())

private fun localTime(millis: Double): String = js("new Date(millis).toTimeString().slice(0, 8)")

// A page sees the pointer only within itself: a panel let go out of the page has no place on the screen to float at.
internal actual fun pointerOnScreen(): DpOffset? = null

// The browser tells the whole page of what is carried over it, not a part of its content ([PageDrops]).
internal actual fun Modifier.filesCarried(target: CarryTarget, pictured: () -> Boolean): Modifier = this
