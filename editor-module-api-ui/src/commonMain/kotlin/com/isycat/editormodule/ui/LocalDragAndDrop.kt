package com.isycat.editormodule.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** What is dragged across the editor the composition shows in, and where it may drop; null outside an editor. */
val LocalDragAndDrop = staticCompositionLocalOf<com.isycat.editormodule.DragAndDrop?> { null }
