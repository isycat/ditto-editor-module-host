package com.isycat.editormodule.frame

import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import toolkit.files.FilePath

internal actual fun timeOfDay(millis: Long): String = localTime(millis.toDouble())

private fun localTime(millis: Double): String = js("new Date(millis).toTimeString().slice(0, 8)")

// A page sees the pointer only within itself: a panel let go out of the page has no place on the screen to float at.
internal actual fun pointerOnScreen(): DpOffset? = null

// A page's drops are the browser's, which the page's own screen does not take yet.
internal actual fun Modifier.filesDropped(onDrop: (List<FilePath>) -> Boolean): Modifier = this
