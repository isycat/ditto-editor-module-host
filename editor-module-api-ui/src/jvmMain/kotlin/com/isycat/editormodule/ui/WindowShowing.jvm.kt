package com.isycat.editormodule.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.awt.LocalAwtWindow

// An AWT window can be hidden with its composition kept, as a window put away: its targets take nothing then.
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal actual fun windowShowing(): (() -> Boolean)? = LocalAwtWindow.current?.let { window -> { window.isShowing } }
