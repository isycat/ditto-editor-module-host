package com.isycat.editormodule.browserapp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.frame.runBrowserEditor
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.sample.NoteModule
import toolkit.ui.Button
import toolkit.ui.Label
import toolkit.ui.Theme

/** Notes, in the page: the notes module on the host's browser frame, its files the origin's own. */
fun main() {
    if (isGuest() || asksFor("alone")) return runCards()
    if (asksFor("cards")) return runNotesWithCards()
    runBrowserEditor(EditorProgram(id = "notes", name = "Notes", directories = true, start = { Start(it) }), listOf(NoteModule()))
}

@Composable
internal fun Start(state: HostDocuments, more: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Label("Notes in the browser", style = Theme.type.heading)
        Spacer(Modifier.height(12.dp))
        Button("New note", primary = true) { state.new(NoteModule.NoteType) }
        more()
    }
}
