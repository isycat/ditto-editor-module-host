package com.isycat.editormodule.frame

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import toolkit.appshell.keys.KeyChord

/**
 * Whether a single-window host layer overlay (Quick Search, Preferences, menu, dialog) currently covers embedded surfaces:
 * read as state by the surfaces alone, the same function throughout, so that nothing else is composed as one opens.
 */
internal val LocalEmbeddedObscured = staticCompositionLocalOf<() -> Boolean> { { false } }

/** Whether the window says something over all it holds that is no popup of its own, as what letting a file go does: a guest's view then shows whole beneath it. */
internal val LocalSaidOver = staticCompositionLocalOf<() -> Boolean> { { false } }

/** Returns OS keyboard focus to the host window (e.g. after an embedded child surface hides, closes, or triggers a host command). */
internal val LocalHostFocus = staticCompositionLocalOf<() -> Unit> { {} }

/** Takes a key pressed in a view embedded in the window, whose keys the window does not see ([LocalEmbeddedKeyHandler]). */
fun interface EmbeddedKeyHandler {
    /**
     * Gives the program [chord], on the interface's thread: with [preview], one the view leaves to the program before it
     * looks at it itself, as the program's own Ctrl+P; else one it looked at and had no use for. Whether the program did
     * anything with it. What its key opens, as quick search, has the keyboard, and the document it was pressed in has it
     * again after ([com.isycat.editormodule.extension.EditorDocument.takeKeyboard]).
     */
    fun pressed(chord: KeyChord, preview: Boolean): Boolean
}

/**
 * Where a document whose view draws and hears its keys itself, as one of another runtime, hands the program the keys it
 * leaves: the window's menu, tabs and documents take each as if it were pressed in the window. Read in the document's
 * content; the same throughout. An `EmbeddedDocument` uses it by itself.
 */
val LocalEmbeddedKeyHandler: ProvidableCompositionLocal<EmbeddedKeyHandler> = staticCompositionLocalOf { EmbeddedKeyHandler { _, _ -> false } }
