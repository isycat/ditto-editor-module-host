package com.isycat.editormodule

import androidx.compose.ui.unit.IntOffset

/** What can be dragged across an editor to drop somewhere: each module and layer says its own (an asset, a part). */
interface Dragged {
    /** As it shows beside the pointer. */
    val name: String
}

/** Somewhere on screen that takes things dragged across the editor. */
interface EditorDropTarget {
    /** Whether the screen [point], in the screen's units, lies on this target. */
    fun contains(point: IntOffset): Boolean
    fun accepts(what: Dragged): Boolean
    fun drop(what: Dragged, point: IntOffset)

    /** What dropping [what] here does, as the dragged thing says beside the pointer: "Add under Carrier". */
    fun describe(what: Dragged): String? = null
}

/** What is being dragged across an editor and where it may drop, which the editor keeps ([com.isycat.editormodule.ui.LocalDragAndDrop]). */
interface DragAndDrop {
    /** What is being dragged to drop elsewhere in the editor, if anything. */
    val dragged: Dragged?

    /** Where dragged things can be dropped: views and fields register while they are on screen. */
    val dropTargets: MutableList<EditorDropTarget>

    /** The drop target the dragged thing is over, which takes it if it is let go there. */
    val dropTargetUnderDrag: EditorDropTarget?
}
