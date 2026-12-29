package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.isycat.compose.ditto.LocalPanelsKept
import com.isycat.compose.ditto.PanelsKept
import com.isycat.editormodule.host.HostDocuments
import toolkit.files.Preferences

/**
 * [content] with the places, sizes and folds of the panels over its view ([com.isycat.compose.ditto.PanelArea]) kept in
 * the program's preferences, for each type of document ([editor], as [com.isycat.editormodule.host.EditorDocument.editor]
 * says; null for what is in no document): a program does nothing for it.
 */
@Composable
internal fun PanelPlacesKept(state: HostDocuments, editor: String?, content: @Composable () -> Unit) {
    val preferences = state.documentContext.preferences
    val kept = remember(preferences, editor) { preferences?.let { PlacesIn(it, panelPlacesKey(editor)) } }
    CompositionLocalProvider(LocalPanelsKept provides kept, content)
}

/** The preference the panels over documents of the type [editor] are kept under. Another character than a key may have is `_` there. */
internal fun panelPlacesKey(editor: String?): String =
    if (editor == null) PLACES else "$PLACES." + editor.map { if (it.isLetterOrDigit() || it in "-_.") it else '_' }.joinToString("")

private const val PLACES = "panel-places"

private class PlacesIn(private val preferences: Preferences, private val key: String) : PanelsKept {
    override fun read(): String? = preferences.read(key)?.takeIf { it.isNotEmpty() }
    override fun write(places: String) = preferences.write(key, places)
}
