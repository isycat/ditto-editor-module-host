@file:OptIn(ExperimentalComposeUiApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DropAnswer
import com.isycat.editormodule.CarryTarget
import com.isycat.editormodule.DropEffect
import toolkit.files.FilePath

// The window's drag: what its system hands it (compose-kmp's native window).
internal actual fun Modifier.filesCarried(target: CarryTarget, pictured: () -> Boolean): Modifier = dragAndDropTarget(
    shouldStartDragAndDrop = { true },
    target = object : DragAndDropTarget {
        private var paths: List<String>? = null
        private var carry = PathsCarried(emptyList(), null)

        override fun onEntered(event: DragAndDropEvent) = answer(event)

        override fun onMoved(event: DragAndDropEvent) = answer(event)

        override fun onExited(event: DragAndDropEvent) = target.left()

        // A drop has ended the carry by now; one that ends over the window otherwise is told here.
        override fun onEnded(event: DragAndDropEvent) {
            paths = null
        }

        override fun onDrop(event: DragAndDropEvent): Boolean = target.dropped(carry(event).letGo, event.position)

        private fun answer(event: DragAndDropEvent) {
            event.answer = when (target.over(carry(event).carried, event.position)) {
                DropEffect.NONE -> DropAnswer.None
                DropEffect.COPY -> DropAnswer.Copy
                DropEffect.LINK -> DropAnswer.Link
            }
            event.systemPicture = pictured()
        }

        /** What [event] carries, looked up on the disk once for all its moves. */
        private fun carry(event: DragAndDropEvent): PathsCarried {
            if (event.files !== paths) {
                paths = event.files
                carry = PathsCarried(event.files.map(FilePath::of), event.text)
            }
            return carry
        }
    },
)
