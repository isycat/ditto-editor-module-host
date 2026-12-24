package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalWindowInfo

/** As compose-native's windows hear of the keyboard's coming and going from their systems. */
@Composable
internal actual fun FollowsUse(use: WindowUse, parent: () -> Long) {
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { use.turned(focused) }
}
