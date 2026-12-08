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
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.documentMenu
import com.isycat.editormodule.host.hostChord
import com.isycat.editormodule.host.hostMenu
import com.isycat.editormodule.host.hostSearchables
import com.isycat.editormodule.host.withKeys
import kotlinx.browser.document
import toolkit.appshell.SavePromptBody
import toolkit.appshell.keys.chordOf
import toolkit.files.Preferences
import toolkit.files.shown
import toolkit.text.loc
import toolkit.ui.BarTab
import toolkit.ui.EditorPopup
import toolkit.ui.EditorTheme
import toolkit.ui.Icons
import toolkit.ui.LocalInterfaceSize
import toolkit.ui.StartTab
import toolkit.ui.TabBar
import toolkit.ui.Theme

/**
 * Runs [program] with [modules] installed in the page, filling it: the standard look's tab bar, menu, quick search and
 * docks, drawn by Compose in a canvas; its files the origin's own ([com.isycat.editormodule.host.BrowserHost]) and its
 * choices the page's storage ([Preferences.shared]).
 */
@OptIn(ExperimentalComposeUiApi::class)
fun runBrowserEditor(program: EditorProgram, modules: List<EditorExtension>) {
    ComposeViewport(checkNotNull(document.body) { "the page has no body to draw in" }) { BrowserEditor(program, modules) }
}

/** [program] with [modules] installed, as [runBrowserEditor] shows it: for a page that composes it among its own content. */
@Composable
fun BrowserEditor(program: EditorProgram, modules: List<EditorExtension>) {
    val scope = rememberCoroutineScope()
    val dialogs = remember { BrowserDialogs() }
    val state = remember {
        val preferences = Preferences.shared()
        HostDocuments(
            program.name, HostExtensions.of(modules), Log(), dialogs, scope, preferences,
            HostSettings(preferences, Command.STANDARD, program.keyScopes, program.mainView),
        )
    }
    CompositionLocalProvider(LocalInterfaceSize provides state.settings.interfaceSize.toFloat()) {
        EditorTheme {
            BrowserScreen(state, program)
            BrowserDialogLayer(dialogs)
        }
    }
}

/**
 * The page's program as every program on the host shows it: the tab bar with the menu, a tab for each document and the
 * start, quick search and undo; below it the document in front with the modules' panels docked round it; the save
 * prompt over it while it asks. Each chord pressed in the page that nothing in it took reaches the program ([hostChord]).
 */
@Composable
fun BrowserScreen(state: HostDocuments, program: EditorProgram) {
    var searching by remember { mutableStateOf(false) }
    val search = {
        state.lookForFiles()
        searching = true
    }
    val keymap = state.settings.keymap
    val front = state.frontOf(null)
    HostEffects(state, program, front, null)
    Column(
        Modifier.fillMaxSize().background(Theme.colors.window).onPreviewKeyEvent { event ->
            // A page's keys come through Compose alone: each pressed, as the desktop window's hook takes AWT's.
            event.type == KeyEventType.KeyDown && chordOf(event)?.let { hostChord(state, it, interfaceHasKeys = false, onSearch = search) } == true
        },
    ) {
        TabBar(
            menu = { HostMenu(state, hostMenu(state, program, search)) },
            tabs = {
                for (document in state.documentsIn(null)) key(document) {
                    TabWithMenu(document, { documentMenu(state, document) }) { menuOpens ->
                        BarTab(
                            document.title, document.icon ?: program.icon ?: Icons.File, front === document, document.tip,
                            dirty = state.unsaved(document), onClose = { state.close(document) }, modifier = menuOpens,
                            preview = state.previews(document),
                        ) { state.show(document) }
                    }
                }
                // A file still opening, as a tab saying so, where its document will show.
                for (file in state.opening.toList()) key(file) {
                    BarTab("Opening {file}…".loc("file" to file.name), program.icon ?: Icons.File, false, file.shown) {}
                }
            },
            actions = { HostBarActions(state, front, searching, search) },
            startTab = StartTab(withKeys("Start: a new document, or one to open".loc, Command.NEW, keymap), shown = front == null) { state.showStart() },
        )
        HostBody(state, program, front, null)
    }
    if (searching) toolkit.ui.QuickSearchLayer({ hostSearchables(state, program, search) }, state.log.failures, finds = FINDS.loc) { searching = false }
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
