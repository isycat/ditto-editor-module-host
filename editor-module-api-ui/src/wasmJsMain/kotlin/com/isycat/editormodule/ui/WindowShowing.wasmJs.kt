package com.isycat.editormodule.ui

import androidx.compose.runtime.Composable

// The page's one canvas is the window: a composition here shows in it.
@Composable
internal actual fun windowShowing(): (() -> Boolean)? = { true }
