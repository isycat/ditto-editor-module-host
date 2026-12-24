package com.isycat.editormodule.frame

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.DesktopNativeWheel

/** As compose-native's windows tell of theirs, at the three lines a step both systems start with. */
internal actual fun wheelTurn(steps: Offset) = WheelTurn(steps, DesktopNativeWheel(scrollAmount = 3, byPage = false, precise = true))
