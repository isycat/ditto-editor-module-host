package com.isycat.editormodule.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import com.isycat.editormodule.extension.EditorDocument

/**
 * The tabs of the window a document shows in, for a document that carries something of its own, as a card dragged off its
 * page: told where that is, they say which other document's tab lies there, light it where that one takes it, and bring
 * it to the front once it rested there. The document it is carried from stays composed for as long, out of sight behind
 * the one shown, so that its drag goes on and what it draws at the pointer still shows ([LocalDocumentTabs]).
 */
interface DocumentTabs {
    /**
     * What this document carries is [at] now, in the window's pixels, as `localToWindow` gives them: the other document whose
     * tab lies there and [takes] it, null where none does. That tab lights, and shows its document after 600 ms, as this
     * document's own does to come back. Called at each move, on the interface's thread, over the tabs or not.
     */
    fun over(at: Offset, takes: (EditorDocument) -> Boolean = { true }): EditorDocument?

    /** It was let go, or taken back: no tab is lit, and this document stays composed only as others do. */
    fun left()
}

/** The tabs of the window the document whose content reads it shows in; null where its host has none to carry to. */
val LocalDocumentTabs = staticCompositionLocalOf<DocumentTabs?> { null }
