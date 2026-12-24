package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.unit.IntSize

/** What came of drawing off screen ([drawOffScreen]). */
internal enum class OffScreen {
    DRAWN,

    /** The window's graphics are not ready yet: a later frame's may be. */
    NOT_YET,

    /** Never here: this system's window gives its graphics to nobody, or the card has no room for a picture of that size. */
    NONE,
}

/**
 * Has [draw] draw on a picture of [size] that nobody sees, by the graphics context of the window drawing its frame now, as
 * the window itself would be drawn on: what the first drawing makes, the GPU's programs and the text's glyphs, is there for
 * the next. Called within a frame's drawing.
 */
internal expect fun drawOffScreen(size: IntSize, draw: (Canvas) -> Unit): OffScreen
