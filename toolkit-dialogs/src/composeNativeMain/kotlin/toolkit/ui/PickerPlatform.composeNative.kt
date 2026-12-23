package toolkit.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draganddrop.DragAndDropEvent
import toolkit.files.FilePath

// What another program drags over compose-kmp's window, on Linux and Windows: its files alone, and only once dropped.
internal actual fun DragAndDropEvent.bringsFiles(): Boolean = true

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun DragAndDropEvent.filesDropped(): List<FilePath> = files.map(FilePath::of)
