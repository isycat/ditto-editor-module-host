package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.EditorSession
import com.isycat.editormodule.host.sessionHome
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.documentMenu
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.host.routesKeys
import com.isycat.editormodule.host.hostMenu
import com.isycat.editormodule.host.hostSearchables
import com.isycat.editormodule.host.withKeys
import kotlinx.browser.document
import toolkit.appshell.SavePromptBody
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.files.shown
import toolkit.text.loc
import toolkit.ui.BarTab
import toolkit.ui.EditorPopup
import toolkit.ui.EditorTheme
import toolkit.ui.Icons
import toolkit.ui.LocalInterfaceSize
import toolkit.ui.LocalTextFocus
import toolkit.ui.StartTab
import toolkit.ui.TabBar
import toolkit.ui.Theme

/**
 * Runs [program] with [modules] installed in the page, filling it: the standard look's tab bar, menu, quick search and
 * docks, drawn by Compose in a canvas; its files the origin's own ([com.isycat.editormodule.host.BrowserHost]) and its
 * choices the page's storage ([Preferences.shared]). A program that reads the keymap before the page shows, as one whose
 * own keys run through it does, makes [settings] itself and passes them in.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun runBrowserEditor(program: EditorProgram, modules: List<EditorExtension>, settings: HostSettings<Command>? = null) {
    ComposeViewport(checkNotNull(document.body) { "the page has no body to draw in" }) { BrowserEditor(program, modules, settings) }
}

/** [program] with [modules] installed, as [runBrowserEditor] shows it: for a page that composes it among its own content. */
@Composable
fun BrowserEditor(program: EditorProgram, modules: List<EditorExtension>, settings: HostSettings<Command>? = null) {
    val scope = rememberCoroutineScope()
    val dialogs = remember { BrowserDialogs() }
    // A page has no quit of its own: it goes as the person closes it, asked first while anything is unsaved.
    val state = remember { EditorSession(program, modules, scope, dialogs, sessionHome(FilePath.of("/"), program.id, scope), onQuit = {}, shared = settings).documents }
    // While anything is unsaved, the page asks before it closes or goes elsewhere, as the desktop's window asks as it closes.
    val leaving = remember { LeavingPage() }
    val unsaved = state.documents.any { state.unsaved(it) }
    androidx.compose.runtime.SideEffect { leaving.ask(unsaved) }
    androidx.compose.runtime.DisposableEffect(leaving) { onDispose { leaving.ask(false) } }
    CompositionLocalProvider(LocalInterfaceSize provides state.settings.interfaceSize.toFloat(), *programColors(program)) {
        EditorTheme {
            BrowserScreen(state, program)
            BrowserDialogLayer(dialogs)
        }
    }
}

/**
 * The page's program as every program on the host shows it ([EditorWindow]): the tab bar with the menu, a tab for each
 * document and the start, quick search and undo; below it the document in front with the modules' panels docked round
 * it; quick search, Preferences, the shortcuts and the save prompt as layers of the page ([LayerWindows]). Each chord
 * pressed in the page reaches the program in the desktop window's order ([InputRouter]).
 */
@Composable
fun BrowserScreen(state: HostDocuments, program: EditorProgram) {
    var searching by remember { mutableStateOf(false) }
    val search = rememberHostSearch(state, program) { searching = true }
    // A page's keys come through Compose alone, in the order the desktop window's take ([InputRouter]).
    val text = checkNotNull(LocalTextFocus.current)
    val keys = remember(state, text) { InputRouter(state, text, search) }
    EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search, searching, onSearched = { searching = false })
}
