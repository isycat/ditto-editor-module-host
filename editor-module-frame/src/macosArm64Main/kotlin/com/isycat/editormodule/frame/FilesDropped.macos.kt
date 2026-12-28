@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import kotlinx.coroutines.launch
import platform.AppKit.NSDragOperation
import platform.AppKit.NSDragOperationCopy
import platform.AppKit.NSDragOperationNone
import platform.AppKit.NSDraggingInfoProtocol
import platform.AppKit.NSPasteboard
import platform.AppKit.NSPasteboardTypeFileURL
import platform.AppKit.NSPasteboardURLReadingFileURLsOnlyKey
import platform.AppKit.NSView
import platform.AppKit.NSViewHeightSizable
import platform.AppKit.NSViewWidthSizable
import platform.AppKit.registerForDraggedTypes
import platform.Foundation.NSPoint
import platform.Foundation.NSURL
import toolkit.files.FilePath
import toolkit.ui.FilePicker
import toolkit.ui.LocalFileDialogs

// AppKit's drop: Compose's own macOS window takes none, so a view over what it draws does, wherever this lies in it.
internal actual fun Modifier.filesDropped(onDrop: (List<FilePath>) -> Boolean): Modifier = this then FilesDroppedElement(onDrop)

private data class FilesDroppedElement(val onDrop: (List<FilePath>) -> Boolean) : ModifierNodeElement<FilesDroppedNode>() {
    override fun create() = FilesDroppedNode(onDrop)

    override fun update(node: FilesDroppedNode) {
        node.onDrop = onDrop
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "filesDropped"
    }
}

private class FilesDroppedNode(var onDrop: (List<FilePath>) -> Boolean) : Modifier.Node(), CompositionLocalConsumerModifierNode, GlobalPositionAwareModifierNode {
    private var lies = Rect.Zero
    private var view: DropView? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        lies = coordinates.boundsInWindow()
    }

    override fun onAttach() {
        coroutineScope.launch {
            // The window has its content's view once it has drawn, not while it is first composed.
            withFrameNanos {}
            val content = currentValueOf(LocalEditorParent)().takeIf { it != 0L }?.let(MacPointer::window)?.contentView ?: return@launch
            view = DropView(content, ::takes, { files -> onDrop(files) }).also(content::addSubview)
        }
    }

    /** Not while the window's own file picker is over it, which asks for a file itself. */
    private fun takes(at: Offset) = lies.contains(at) && (currentValueOf(LocalFileDialogs) as? FilePicker)?.showing != true

    override fun onDetach() {
        view?.removeFromSuperview()
        view = null
    }
}

/**
 * All of [content], a window's, for what is dragged over it alone: it draws nothing, and a press goes to what is under it.
 * Files let go where [takes] says, in the content's own pixels, go to [onDrop], which answers whether it took them.
 */
private class DropView(content: NSView, private val takes: (Offset) -> Boolean, private val onDrop: (List<FilePath>) -> Boolean) : NSView(content.bounds) {
    init {
        autoresizingMask = NSViewWidthSizable or NSViewHeightSizable
        registerForDraggedTypes(listOf(NSPasteboardTypeFileURL))
    }

    override fun hitTest(point: CValue<NSPoint>): NSView? = null

    override fun draggingEntered(sender: NSDraggingInfoProtocol): NSDragOperation = operation(sender)

    override fun draggingUpdated(sender: NSDraggingInfoProtocol): NSDragOperation = operation(sender)

    // Copied, never moved: the files stay where they are. A source that lets nobody copy, as the Dock's, keeps them.
    private fun operation(drag: NSDraggingInfoProtocol): NSDragOperation =
        if (takes(place(drag)) && drag.draggingSourceOperationMask and NSDragOperationCopy != 0uL) NSDragOperationCopy else NSDragOperationNone

    override fun performDragOperation(sender: NSDraggingInfoProtocol): Boolean {
        val files = files(sender.draggingPasteboard)
        return files.isNotEmpty() && onDrop(files)
    }

    /** Where [drag] is, from the content's left and top, in device pixels. */
    private fun place(drag: NSDraggingInfoProtocol): Offset {
        val scale = window?.backingScaleFactor ?: 1.0
        val high = bounds.useContents { size.height }
        // From the view's bottom, as AppKit counts in a view of its own.
        return convertPoint(drag.draggingLocation, fromView = null).useContents { Offset((x * scale).toFloat(), ((high - y) * scale).toFloat()) }
    }

    /** The files on [pasteboard]; Finder may name one by its number on the disk, which its path is asked for. */
    private fun files(pasteboard: NSPasteboard): List<FilePath> =
        pasteboard.readObjectsForClasses(listOf(NSURL), mapOf<Any?, Any?>(NSPasteboardURLReadingFileURLsOnlyKey to true)).orEmpty()
            .mapNotNull { (it as? NSURL)?.filePathURL?.path?.let(FilePath::of) }
}
