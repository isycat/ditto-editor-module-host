package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.hostSearchables
import toolkit.appshell.SavePromptBody
import toolkit.text.loc
import toolkit.ui.EditorPopup
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.Theme

/**
 * What a program drawn in one window or page draws over its screen, as layers of it: quick search while [searching]
 * ([onSearch] searching again, [onSearched] once it is put away), Preferences and the keyboard shortcuts while they are
 * open, as the desktop frame shows them in windows of their own, and the save prompt while closing asks about unsaved
 * documents.
 */
@Composable
fun InWindowLayers(state: HostDocuments, program: EditorProgram, searching: Boolean, onSearch: () -> Unit, onSearched: () -> Unit) {
    if (searching) toolkit.ui.QuickSearchLayer({ hostSearchables(state, program, onSearch) }, state.log.failures, finds = FINDS.loc, onDismiss = onSearched)
    if (state.preferencesOpen) {
        val pages = hostPreferencesPages(state, program)
        var shown by remember { mutableStateOf(pages.first()) }
        WindowLayer("Preferences".loc, DpSize(600.dp, 560.dp), onClose = { state.preferencesOpen = false }) { modifier ->
            toolkit.appshell.PreferencesContent(pages, shown, modifier) { shown = it }
        }
    }
    if (state.shortcutsOpen) {
        WindowLayer("Keyboard shortcuts".loc, DpSize(560.dp, 640.dp), onClose = { state.shortcutsOpen = false }) { modifier ->
            ShortcutsContent(state.settings.keymap, shortcutGroups(HOST_SHORTCUTS, state.extensions.shortcuts), modifier)
        }
    }
    state.open.asking?.takeIf { it.over == null }?.let { asked ->
        val names = asked.documents.map(state.open::title)
        EditorPopup(
            onDismissRequest = state.open::cancelAsked, alignment = Alignment.Center, focusable = true,
            onPreviewKeyEvent = { event ->
                when {
                    event.type != KeyEventType.KeyDown -> false
                    event.key == Key.Enter || event.key == Key.NumPadEnter -> true.also { state.open.saveAsked() }
                    event.key == Key.Escape -> true.also { state.open.cancelAsked() }
                    else -> false
                }
            },
        ) {
            Box(Modifier.size(460.dp, if (names.size == 1) 180.dp else 230.dp)) {
                SavePromptBody(names, state.open::saveAsked, state.open::discardAsked, state.open::cancelAsked, Modifier.fillMaxSize())
            }
        }
    }
}

/** What quick search finds besides commands ([hostSearchables]). */
private const val FINDS: toolkit.text.SourceText = "files opened lately"

/**
 * What the desktop frame shows in a window of its own, [title]d, as a layer over the screen at most [size] large: its
 * title over its content, closed by Escape, a click outside it, or its close button.
 */
@Composable
private fun WindowLayer(title: String, size: DpSize, onClose: () -> Unit, content: @Composable (Modifier) -> Unit) {
    EditorPopup(
        onDismissRequest = onClose, alignment = Alignment.Center, focusable = true,
        onPreviewKeyEvent = { event -> (event.type == KeyEventType.KeyDown && event.key == Key.Escape).also { if (it) onClose() } },
    ) {
        Column(Modifier.sizeIn(maxWidth = size.width, maxHeight = size.height).fillMaxSize().background(Theme.colors.panel)) {
            Row(Modifier.fillMaxWidth().background(Theme.colors.header).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(title, Modifier.weight(1f), style = Theme.type.label)
                IconButton(Icons.Close, "Close".loc, onClick = onClose)
            }
            content(Modifier.weight(1f).fillMaxWidth())
        }
    }
}
