package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.unit.IntSize

/** Compose's own window on macOS gives nobody its Metal context. */
internal actual fun drawOffScreen(size: IntSize, draw: (Canvas) -> Unit): OffScreen = OffScreen.NONE
