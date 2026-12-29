package com.isycat.editormodule.frame

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.geometry.Offset
import com.isycat.editormodule.Carried
import com.isycat.editormodule.CarryTarget
import com.isycat.editormodule.DropEffect
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.dnd.DropTargetEvent
import toolkit.files.filePath

// AWT's drag: the system's file list, or its text. AWT draws no picture of it over a window, so there is none to hide.
@OptIn(ExperimentalComposeUiApi::class)
internal actual fun Modifier.filesCarried(target: CarryTarget, pictured: () -> Boolean): Modifier = dragAndDropTarget(
    shouldStartDragAndDrop = { event -> (event.nativeEvent as? DropTargetDragEvent)?.let { it.isDataFlavorSupported(FILES) || it.isDataFlavorSupported(TEXT) } == true },
    target = object : DragAndDropTarget {
        /** Read once for all its moves; null until then. */
        private var carried: Carried? = null

        /** What the last move answered, in AWT's words: what is let go is taken so. */
        private var action = DnDConstants.ACTION_COPY

        override fun onEntered(event: DragAndDropEvent) = answer(event)

        override fun onMoved(event: DragAndDropEvent) = answer(event)

        override fun onExited(event: DragAndDropEvent) = target.left()

        override fun onEnded(event: DragAndDropEvent) {
            carried = null
        }

        override fun onDrop(event: DragAndDropEvent): Boolean {
            val drop = event.nativeEvent as? DropTargetDropEvent ?: return false
            // Never moved: a program that lets its files be moved deletes them after.
            drop.acceptDrop(action)
            return target.dropped(pathsOf(drop.transferable)?.letGo ?: return false.also { target.left() }, drop.at(drop.location))
        }

        private fun answer(event: DragAndDropEvent) {
            val drag = event.nativeEvent as? DropTargetDragEvent ?: return
            val what = carried ?: carriedBy(drag).also { carried = it }
            val effect = target.over(what, drag.at(drag.location))
            if (effect == DropEffect.NONE) return drag.rejectDrag()
            action = if (effect == DropEffect.LINK && drag.sourceActions and DnDConstants.ACTION_LINK != 0) DnDConstants.ACTION_LINK else DnDConstants.ACTION_COPY
            drag.acceptDrag(action)
        }
    },
)

private val FILES = DataFlavor.javaFileListFlavor
private val TEXT = DataFlavor.stringFlavor

/** What [drag] carries; its files unnamed where the system holds them back until they are let go. */
private fun carriedBy(drag: DropTargetDragEvent): Carried =
    runCatching { pathsOf(drag.transferable) }.getOrNull()?.carried
        ?: if (drag.isDataFlavorSupported(FILES)) Carried(null, null) else Carried(emptyList(), emptyList(), text = true)

/** The files [from] holds, or its text where it holds none; null where neither can be read. */
private fun pathsOf(from: Transferable): PathsCarried? {
    @Suppress("UNCHECKED_CAST")
    val files = if (from.isDataFlavorSupported(FILES)) runCatching { from.getTransferData(FILES) as List<java.io.File> }.getOrNull().orEmpty() else emptyList()
    if (files.isNotEmpty()) return PathsCarried(files.map { it.toPath().filePath }, null)
    val text = if (from.isDataFlavorSupported(TEXT)) runCatching { from.getTransferData(TEXT) as String }.getOrNull() else null
    return text?.takeIf { it.isNotEmpty() }?.let { PathsCarried(emptyList(), it) }
}

/** [point] of the component dragged over, in its window's own pixels. */
private fun DropTargetEvent.at(point: java.awt.Point): Offset {
    val scale = dropTargetContext.component.graphicsConfiguration?.defaultTransform?.scaleX?.toFloat() ?: 1f
    return Offset(point.x * scale, point.y * scale)
}
