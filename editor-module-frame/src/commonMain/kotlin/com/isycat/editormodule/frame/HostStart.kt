package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.PresetGroup
import com.isycat.compose.ditto.RecentDocument
import com.isycat.compose.ditto.StartAction
import com.isycat.compose.ditto.StartPage
import com.isycat.editormodule.app.SHOW_IN_FILE_MANAGER
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.Command
import toolkit.files.FilePath
import toolkit.files.shown
import toolkit.text.loc
import toolkit.ui.Icons
import toolkit.ui.clearOfNotice
import toolkit.ui.keyCaps

/**
 * What a program shows with no document open ([EditorProgram.start]), the same page in each: its mark, its name and what
 * it is for ([EditorProgram.about]) with up to three [actions] at the left; what was worked on lately and what to start
 * from at the right; the mark once more, large and faint, off the corner. Typing anywhere finds among both.
 *
 * A program gives what is its own: pictures of its recent documents, its [presets], more under the actions ([side]), its
 * own cards under all of it ([below]), and a preset's settings in a panel [beside] the tiles, which give way to it.
 *
 * It stands below a notice that stays, in a window of any width: the notice would cover the heading of what was worked on.
 */
@Composable
fun HostStart(
    state: HostDocuments,
    program: EditorProgram,
    actions: List<StartAction> = startActions(state, program),
    recent: List<RecentDocument> = recentOnStart(state, program),
    presets: List<PresetGroup> = emptyList(),
    recentName: String = Ditto.words.recent,
    /** What its search field says while empty; none shows, until something is typed, where null. */
    search: String? = null,
    side: (@Composable ColumnScope.() -> Unit)? = null,
    below: (@Composable ColumnScope.() -> Unit)? = null,
    beside: (@Composable () -> Unit)? = null,
    /** One heading over all [presets], as "New from a preset", each group then under a small name; each has a large one without it. */
    presetsName: String = "",
) {
    val about = program.about
    // As the page shows, and as its window is used again: a drive may have come or gone meanwhile.
    val used = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(state, used) { if (used) state.lookForRecent() }
    // Files held near its edges scroll it.
    val carry = LocalCarryHere.current
    StartPage(
        program.name, about?.line.orEmpty(), programMark(program), actions, recent, presets, Modifier.clearOfNotice(),
        wordmark = about?.wordmark, foot = about?.version.orEmpty(), recentName = recentName, search = search, side = side, below = below, beside = beside,
        presetsName = presetsName, carried = { carry?.place },
    )
}

@Deprecated("Kept for programs built against 0.46.0", level = DeprecationLevel.HIDDEN)
@Composable
fun HostStart(
    state: HostDocuments, program: EditorProgram, actions: List<StartAction> = startActions(state, program), recent: List<RecentDocument> = recentOnStart(state, program),
    presets: List<PresetGroup> = emptyList(), recentName: String = Ditto.words.recent, search: String? = null, side: (@Composable ColumnScope.() -> Unit)? = null,
    below: (@Composable ColumnScope.() -> Unit)? = null, beside: (@Composable () -> Unit)? = null,
) = HostStart(state, program, actions, recent, presets, recentName, search, side, below, beside, "")

/**
 * How a program begins, as its menu has it: opening a directory where it works in one ([EditorProgram.directories]), a new
 * file where New makes one at once, and opening a file.
 */
fun startActions(state: HostDocuments, program: EditorProgram): List<StartAction> {
    val keymap = state.settings.keymap
    return buildList {
        if (program.directories) add(StartAction("Open a directory…".loc, "", Icons.Directory) { state.chooseDirectory() })
        // A program whose New shows this page has its own ways to begin.
        if (Command.NEW in state.ownCommands) add(StartAction("New…".loc, "", Icons.Plus, keyCaps(keymap.label(Command.NEW))) { state.runs(Command.NEW) })
        else if (state.newMakesDocument) add(StartAction("New file".loc, "", Icons.Plus, keyCaps(keymap.label(Command.NEW))) { state.newDocument() })
        add(
            StartAction("Open…".loc, "", Icons.File, keyCaps(keymap.label(Command.OPEN))) {
                if (Command.OPEN in state.ownCommands) state.runs(Command.OPEN) else state.chooseFile()
            },
        )
    }
}

/**
 * What was worked on lately: the directories of a program that works in one ([EditorProgram.directories]), another's files.
 * One no longer there says so, and can be found again. A right click takes any of them out, or shows it in the file manager.
 */
fun recentOnStart(state: HostDocuments, program: EditorProgram): List<RecentDocument> =
    if (program.directories) state.recentDirectoriesKept.map { kept ->
        val directory = kept.file
        RecentDocument(
            directory.name, directory.shown, kept.missing, { state.findRecentDirectory(directory) }, { state.forgetRecentDirectory(directory) }, menu = { recentMenu(state, directory, kept.missing) },
            onOpen = { state.openDirectory(directory) }, icon = Icons.Directory,
        )
    } else state.recentKept.map { kept ->
        val file = kept.file
        RecentDocument(
            file.name, file.shown, kept.missing, { state.findRecent(file) }, { state.forgetRecent(file) }, menu = { recentMenu(state, file, kept.missing) },
            onOpen = { state.open(file) }, icon = program.icon ?: Icons.File,
        )
    }

/**
 * What a right click on [file], opened lately, has beside Remove: a program that gives its own recent documents, as with
 * pictures, gives this as their [RecentDocument.menu], and [HostDocuments.forgetRecent] as their [RecentDocument.onRemove].
 */
fun recentMenu(state: HostDocuments, file: FilePath, missing: Boolean = false): List<MenuEntry> =
    if (missing || !state.platform.hasFileManager) emptyList() else listOf(MenuItem(SHOW_IN_FILE_MANAGER.loc, DittoIcons.FolderOpen) { state.reveal(file) })
