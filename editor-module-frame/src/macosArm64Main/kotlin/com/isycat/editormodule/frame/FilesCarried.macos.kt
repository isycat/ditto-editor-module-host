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
import com.isycat.editormodule.CarryTarget
import com.isycat.editormodule.DropEffect
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import kotlinx.coroutines.launch
import platform.AppKit.NSDragOperation
import platform.AppKit.NSDragOperationCopy
import platform.AppKit.NSDragOperationLink
import platform.AppKit.NSDragOperationNone
import platform.AppKit.NSDraggingInfoProtocol
import platform.AppKit.NSPasteboard
import platform.AppKit.NSPasteboardTypeFileURL
import platform.AppKit.NSPasteboardTypeString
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

// AppKit's drag: Compose's own macOS window takes none, so a view over what it draws does, wherever this lies in it. The
// picture of what is dragged is the program's it comes from.
internal actual fun Modifier.filesCarried(target: CarryTarget, pictured: () -> Boolean): Modifier = this then FilesCarriedElement(target)

private data class FilesCarriedElement(val target: CarryTarget) : ModifierNodeElement<FilesCarriedNode>() {
    override fun create() = FilesCarriedNode(target)

    override fun update(node: FilesCarriedNode) {
        node.target = target
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "filesCarried"
    }
}

private class FilesCarriedNode(var target: CarryTarget) : Modifier.Node(), CompositionLocalConsumerModifierNode, GlobalPositionAwareModifierNode {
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
            view = DropView(content, ::takes) { target }.also(content::addSubview)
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
 * What is carried where [takes] says, in the content's own pixels, is told to [target].
 */
private class DropView(content: NSView, private val takes: (Offset) -> Boolean, private val target: () -> CarryTarget) : NSView(content.bounds) {
    /** What is carried, read once for all its moves; null while nothing is, or nothing that could be taken. */
    private var carry: PathsCarried? = null

    init {
        autoresizingMask = NSViewWidthSizable or NSViewHeightSizable
        registerForDraggedTypes(listOf(NSPasteboardTypeFileURL, NSPasteboardTypeString))
    }

    override fun hitTest(point: CValue<NSPoint>): NSView? = null

    override fun draggingEntered(sender: NSDraggingInfoProtocol): NSDragOperation {
        carry = carried(sender.draggingPasteboard)
        return operation(sender)
    }

    override fun draggingUpdated(sender: NSDraggingInfoProtocol): NSDragOperation = operation(sender)

    override fun draggingExited(sender: NSDraggingInfoProtocol?) {
        if (carry != null) target().left()
        carry = null
    }

    // Copied or linked, never moved: the files stay where they are. A source that allows neither, as the Dock, keeps them.
    private fun operation(drag: NSDraggingInfoProtocol): NSDragOperation {
        val what = carry ?: return NSDragOperationNone
        val at = place(drag)
        if (!takes(at)) return NSDragOperationNone.also { target().left() }
        val allowed = drag.draggingSourceOperationMask
        return when (target().over(what.carried, at)) {
            DropEffect.NONE -> NSDragOperationNone
            DropEffect.LINK -> if (allowed and NSDragOperationLink != 0uL) NSDragOperationLink else allowed and NSDragOperationCopy
            DropEffect.COPY -> allowed and NSDragOperationCopy
        }
    }

    override fun performDragOperation(sender: NSDraggingInfoProtocol): Boolean {
        val what = carry ?: return false
        carry = null
        return target().dropped(what.letGo, place(sender))
    }

    /** Where [drag] is, from the content's left and top, in device pixels. */
    private fun place(drag: NSDraggingInfoProtocol): Offset {
        val scale = window?.backingScaleFactor ?: 1.0
        val high = bounds.useContents { size.height }
        // From the view's bottom, as AppKit counts in a view of its own.
        return convertPoint(drag.draggingLocation, fromView = null).useContents { Offset((x * scale).toFloat(), ((high - y) * scale).toFloat()) }
    }

    /** The files on [pasteboard], or its text where it has none; Finder may name one by its number on the disk, which its path is asked for. */
    private fun carried(pasteboard: NSPasteboard): PathsCarried? {
        val files = pasteboard.readObjectsForClasses(listOf(NSURL), mapOf<Any?, Any?>(NSPasteboardURLReadingFileURLsOnlyKey to true)).orEmpty()
            .mapNotNull { (it as? NSURL)?.filePathURL?.path?.let(FilePath::of) }
        val text = if (files.isEmpty()) pasteboard.stringForType(NSPasteboardTypeString)?.takeIf { it.isNotEmpty() } else null
        return if (files.isEmpty() && text == null) null else PathsCarried(files, text)
    }
}
