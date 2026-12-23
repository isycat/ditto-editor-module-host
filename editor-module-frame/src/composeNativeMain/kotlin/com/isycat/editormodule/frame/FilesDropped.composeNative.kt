package com.isycat.editormodule.frame

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import toolkit.files.FilePath

// The window's drop: the files its system hands it (compose-kmp's native window), opened as Open opens them.
@OptIn(ExperimentalComposeUiApi::class)
internal actual fun Modifier.filesDropped(onDrop: (List<FilePath>) -> Boolean): Modifier = dragAndDropTarget(
    shouldStartDragAndDrop = { true },
    target = object : DragAndDropTarget {
        override fun onDrop(event: DragAndDropEvent): Boolean = onDrop(event.files.map(FilePath::of))
    },
)
