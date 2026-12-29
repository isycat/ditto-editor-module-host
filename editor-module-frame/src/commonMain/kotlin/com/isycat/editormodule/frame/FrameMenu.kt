package com.isycat.editormodule.frame

import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.PreferencesDocument
import com.isycat.editormodule.host.hostMenu
import com.isycat.editormodule.host.hostSearchables
import toolkit.text.SourceText
import toolkit.text.loc
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import toolkit.ui.SearchKind
import toolkit.ui.SearchResult

/** The entry that hands the person the document in front as a download ([HostDocuments.download]). */
internal const val DOWNLOAD_COPY: SourceText = "Download a copy"

/** The host's menu ([hostMenu]) with the frame's own entries: [DOWNLOAD_COPY] after Save as, where the program's order has that in the menu itself, on a platform with downloads, a page's. */
internal fun frameMenu(state: HostDocuments, program: EditorProgram, onSearch: () -> Unit): List<MenuItem> {
    val menu = hostMenu(state, program, onSearch)
    if (!state.platform.downloads) return menu
    val after = menu.indexOfFirst { it.label == "Save as…".loc } + 1
    if (after == 0) return menu
    val can = downloadable(state)
    val why = if (can) null else if (state.front == null) "No document is open".loc else "Preferences are in no file of their own".loc
    return menu.toMutableList().apply { add(after, MenuItem(DOWNLOAD_COPY.loc, icon = Icons.Import, enabled = can, tip = why) { download(state) }) }
}

/** What quick search finds in the program ([hostSearchables]), the frame's own entries with it. */
internal fun frameSearchables(state: HostDocuments, program: EditorProgram, onSearch: () -> Unit): List<SearchResult> {
    val found = hostSearchables(state, program, onSearch)
    if (!state.platform.downloads) return found
    return found + SearchResult(DOWNLOAD_COPY.loc, program.name, SearchKind.COMMAND, Icons.Import, enabled = downloadable(state)) { download(state) }
}

private fun downloadable(state: HostDocuments): Boolean = state.front.let { it != null && it !is PreferencesDocument }

private fun download(state: HostDocuments) {
    state.front?.let(state::download)
}
