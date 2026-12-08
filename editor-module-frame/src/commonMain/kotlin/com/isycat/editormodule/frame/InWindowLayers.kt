package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.hostSearchables
import toolkit.appshell.SavePromptBody
import toolkit.text.loc
import toolkit.ui.EditorPopup

/**
 * What a program drawn in one window or page draws over its screen, as layers of it: quick search while [searching]
 * ([onSearch] searching again, [onSearched] once it is put away), and the save prompt while closing asks about unsaved
 * documents.
 */
@Composable
fun InWindowLayers(state: HostDocuments, program: EditorProgram, searching: Boolean, onSearch: () -> Unit, onSearched: () -> Unit) {
    if (searching) toolkit.ui.QuickSearchLayer({ hostSearchables(state, program, onSearch) }, state.log.failures, finds = FINDS.loc, onDismiss = onSearched)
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
