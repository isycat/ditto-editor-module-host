package com.isycat.editormodule.frame

import androidx.compose.ui.Modifier
import toolkit.files.FilePath

// Compose's own macOS window takes no drops from Finder yet: its DragAndDropEvent carries nothing.
internal actual fun Modifier.filesDropped(onDrop: (List<FilePath>) -> Boolean): Modifier = this
