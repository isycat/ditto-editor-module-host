package com.isycat.editormodule.ui

import androidx.compose.runtime.Composable

// Targets leave with their composition (DisposableEffect), which a native window disposes as it closes.
@Composable
internal actual fun windowShowing(): (() -> Boolean)? = { true }
