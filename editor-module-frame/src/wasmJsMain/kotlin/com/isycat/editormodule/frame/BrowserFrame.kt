package com.isycat.editormodule.frame

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.ComposeViewport
import com.isycat.compose.ditto.takePinches
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.EditorSession
import com.isycat.editormodule.host.sessionHome
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.WindowCarry
import com.isycat.editormodule.CarryTarget
import com.isycat.editormodule.LetGo
import com.isycat.editormodule.host.HostPlatform
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.host.systemHost
import kotlinx.browser.document
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import toolkit.bugs.BugFiling
import toolkit.bugs.BugSource
import toolkit.bugs.defaultBugSubmitter
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.text.loc
import toolkit.files.shown
import toolkit.ui.BugReportLayer
import toolkit.ui.BugReporter
import toolkit.ui.EditorTheme
import toolkit.ui.InPageLetters
import toolkit.ui.LocalBugReporter
import toolkit.ui.LocalFilesToAttach
import toolkit.ui.LocalInterfaceSize
import toolkit.ui.Label
import toolkit.ui.LocalPageFiles
import toolkit.ui.LocalTextFocus
import toolkit.ui.PageFiles
import toolkit.ui.PagePictures
import toolkit.ui.Theme
import toolkit.ui.host.IdlePrefetched

/**
 * Runs [program] with [modules] installed in the page, filling it: the standard look's tab bar, menu, quick search and
 * docks, drawn by Compose in a canvas; its files the origin's own ([com.isycat.editormodule.host.BrowserHost]) and its
 * choices the page's storage ([Preferences.shared]). A program that reads the keymap before the page shows, as one whose
 * own keys run through it does, makes [settings] itself and passes them in. One that works on files of its own kind
 * brings its [platform] (a [com.isycat.editormodule.host.BrowserHost] over its files), one that makes its own documents
 * [makeDocuments] (as an IDE working in directories does), and [titleBarIcon] is its mark at the tab bar's left.
 *
 * Loaded by another program's page as its guest ([PageGuest]), it shows its documents in that one's window instead, which
 * has the tab bar and all that is in it, Preferences and the save prompt; [makeDocuments] and [titleBarIcon] are then not
 * asked for.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun runBrowserEditor(
    program: EditorProgram,
    modules: List<EditorExtension>,
    settings: HostSettings<Command>? = null,
    platform: HostPlatform = systemHost,
    makeDocuments: (EditorSession) -> HostDocuments = { session -> session.standardDocuments() },
    titleBarIcon: Painter? = null,
) {
    if (runsAsGuest(program, modules, settings, platform)) return
    val ui = CoroutineScope(Dispatchers.Main)
    ComposeViewport(checkNotNull(document.body) { "the page has no body to draw in" }) {
        IdlePrefetched(ui) { BrowserEditor(program, modules, settings, platform, makeDocuments, titleBarIcon) }
    }
}

/** [program] with [modules] installed, as [runBrowserEditor] shows it: for a page that composes it among its own content. */
@Composable
fun BrowserEditor(
    program: EditorProgram,
    modules: List<EditorExtension>,
    settings: HostSettings<Command>? = null,
    platform: HostPlatform = systemHost,
    makeDocuments: (EditorSession) -> HostDocuments = { session -> session.standardDocuments() },
    titleBarIcon: Painter? = null,
) {
    remember { toolkit.ui.InterfaceLook.opens(kotlinx.browser.window.innerWidth.dp) }
    val scope = rememberCoroutineScope()
    val computer = remember { BrowserComputerFiles(platform) }
    val dialogs = remember { BrowserDialogs(platform, computer) }
    val state = remember { pageSession(program, modules, scope, dialogs, settings, platform, makeDocuments).documents }
    // While anything is unsaved, the page asks before it closes or goes elsewhere, as the desktop's window asks as it closes.
    val leaving = remember { LeavingPage() }
    val unsaved = state.documents.any { state.unsaved(it) }
    androidx.compose.runtime.SideEffect { leaving.ask(unsaved) }
    androidx.compose.runtime.DisposableEffect(leaving) { onDispose { leaving.ask(false) } }
    // What a web page shown in a view names is read from the program's files, within the directory worked in.
    val pageFiles = remember(state, platform) { PageFiles(platform.files) { state.workspace } }
    CompositionLocalProvider(
        LocalInterfaceSize provides state.settings.interfaceSize.toFloat(), toolkit.ui.LocalAppIcon provides titleBarIcon, LocalPageFiles provides pageFiles,
        *programColors(program),
    ) {
        // Files dropped on the page from the computer answer an Open being asked, or else go to the document in front or open.
        // What shows hears of them while they are carried, but for an Open being asked, which has them alone.
        val carry = remember(state) { WindowCarry(state, program, scope) }
        val drops = remember(state) {
            PageDrops(
                { carry.takeUnless { dialogs.opening } },
                { what, target, at -> scope.launch { takeLetGo(what, target, at, state, computer) } },
                { files -> scope.launch { takeDropped(files, state, dialogs, computer) } },
            )
        }
        androidx.compose.runtime.DisposableEffect(drops) {
            val stop = drops.listen()
            onDispose { stop() }
        }
        EditorTheme { InPageLetters {
            CompositionLocalProvider(LocalWindowCarry provides carry, LocalSaidOver provides { drops.over }) { BrowserScreen(state, program) }
            // A page that shows it under a loading note (toolkit.ui.showWebApp) takes the note away now.
            toolkit.ui.AppDrawn()
            SideEffect { dialogs.dropping = drops.over }
            BrowserDialogLayer(dialogs)
            // An Open being asked says itself that a drop answers it, and a target of its own what letting go does.
            if (drops.over && !dialogs.opening && !carry.targeted) DropHint(if (state.front?.dropPatterns.isNullOrEmpty()) "Drop files to open them".loc else "Drop files to add or open them".loc)
        } }
    }
}

/** The page's run of [program], on [platform]'s files, its choices and unsaved work in the page's storage. */
internal fun pageSession(
    program: EditorProgram,
    modules: List<EditorExtension>,
    scope: CoroutineScope,
    dialogs: BrowserDialogs,
    settings: HostSettings<Command>?,
    platform: HostPlatform,
    makeDocuments: (EditorSession) -> HostDocuments,
): EditorSession = EditorSession(
    program, modules, scope, dialogs, sessionHome(FilePath.of("/"), program.id, scope),
    // A page has no quit of its own: it goes as the person closes it, asked first while anything is unsaved.
    onQuit = {}, platform = platform, shared = settings, makeDocuments = makeDocuments,
)

/**
 * Takes [files] dropped on the page: the answer to the Open [dialogs] is asking, where it asks; otherwise the document in
 * front's, where it takes them ([HostDocuments.offered]), or else those the program opens open as Open opens them. What
 * either takes is kept among the origin's files first, and with a file that opens all that were dropped with it, side by
 * side under their own names, as a deck of cards has its pictures. Nothing is kept where nothing takes any, and [state]
 * says why.
 */
internal suspend fun takeDropped(files: List<ComputerFile>, state: HostDocuments, dialogs: BrowserDialogs, computer: ComputerFiles) {
    if (dialogs.opening) return dialogs.dropped(files)
    val named = files.map { FilePath.of("/" + it.name) }
    val front = state.front
    val offered = state.offered(named, front)
    val opened = named.filter { state.extensions.typesFor(it).isNotEmpty() }
    if (offered.isEmpty() && opened.isEmpty()) {
        state.openDropped(named)
        return
    }
    val wanted = if (offered.isEmpty()) files else files.filterIndexed { i, _ -> named[i] in offered }
    val together = offered.isEmpty() && opened.size < files.size
    val directory = if (together) computer.directoryFor(files, opened.first().nameWithoutExtension) else FilePath.of("/")
    var unread: String? = null
    val kept = wanted.mapNotNull { file ->
        try {
            computer.keep(file, directory)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            null.also { unread = unread ?: failure.message ?: failure::class.simpleName }
        }
    }
    // The document may have closed while its files were copied: they are then the program's to open, or no one's.
    val taken = kept.isEmpty() || state.dropped(kept, front.takeIf { offered.isNotEmpty() && it in state.documents })
    if (!taken) kept.forEach { computer.discard(it) }
    if (unread == null) return
    // A document that shows puts away what is said before it.
    snapshotFlow { state.opening.isEmpty() }.first { it }
    if (!taken || state.problem == null) state.problem = unread
}

/**
 * Gives [target], what showed as it was let go [at] a place on it, [what] was: its files and directories copied among the
 * origin's files first, the files of one drop side by side under their own names. What can't be read is left out, and
 * [state] says why; nothing stays kept that [target] does not take.
 */
internal suspend fun takeLetGo(what: PageLetGo, target: CarryTarget, at: Offset, state: HostDocuments, computer: ComputerFiles) {
    var unread: String? = null
    suspend fun kept(keep: suspend () -> FilePath): FilePath? = try {
        keep()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        null.also { unread = unread ?: failure.message ?: failure::class.simpleName }
    }
    val together = what.files.firstOrNull()?.let { computer.directoryFor(what.files, FilePath.of("/" + it.name).nameWithoutExtension) }
    val files = what.files.mapNotNull { kept { computer.keep(it, together!!) } }
    val directories = what.directories.mapNotNull { kept { computer.keep(it) } }
    if (files.isEmpty() && directories.isEmpty() && what.text == null) target.left()
    else if (!target.dropped(LetGo(files, directories, what.text), at)) (files + directories).forEach { computer.discard(it) }
    unread?.let { state.problem = it }
}

/** Over the whole page while files are dragged over it: what dropping them does. */
@Composable
private fun DropHint(text: String) {
    Box(Modifier.fillMaxSize().background(Theme.colors.window.copy(alpha = DROP_HINT_ALPHA)), contentAlignment = Alignment.Center) {
        Label(text, style = Theme.type.heading)
    }
}

// Enough of the page stays seen under the hint to show the drop lands on it.
private const val DROP_HINT_ALPHA = 0.8f

/**
 * The page's program as every program on the host shows it ([EditorWindow]): the tab bar with the menu, a tab for each
 * document and the start, quick search and undo; below it the document in front with the modules' panels docked round
 * it; quick search, Preferences, the shortcuts and the save prompt as layers of the page ([LayerWindows]). Each chord
 * pressed in the page reaches the program in the desktop window's order ([InputRouter]).
 */
@Composable
fun BrowserScreen(state: HostDocuments, program: EditorProgram) {
    // A touchpad's pinch zooms the view it is over, never the page, however the page was started.
    remember { takePinches() }
    var searching by remember { mutableStateOf(false) }
    val search = rememberHostSearch(state, program) { searching = true }
    // A page's keys come through Compose alone, in the order the desktop window's take ([InputRouter]).
    val text = checkNotNull(LocalTextFocus.current)
    val keys = remember(state, text) { InputRouter(state, text, search) }
    // But for modifier keys by themselves, which the browser tells of whole ([PageKeys]).
    androidx.compose.runtime.DisposableEffect(keys) {
        val stop = PageKeys(keys).listen()
        onDispose { stop() }
    }
    androidx.compose.runtime.DisposableEffect(state) {
        PageWindow.documents = state
        onDispose { if (PageWindow.documents === state) PageWindow.documents = null }
    }
    val reporter = rememberPageReporter(state, program)
    val desktopApp = remember(program) { desktopAppOffer(program) }
    CompositionLocalProvider(
        LocalEditorParent provides { THE_PAGE }, LocalBugReporter provides reporter, LocalFilesToAttach provides ::filesToAttach, LocalDesktopAppOffer provides desktopApp,
    ) {
        InPageLetters {
            EditorWindow(
                state, program, LayerWindows, keys, composeKeys = true, search, searching, onSearched = { searching = false },
                // The program's own use for the key comes first, as on a desktop.
                onPreviewKey = { reporter.holds(it) || !keys.binds(it) && reporter.key(it) },
            )
            BugReportLayer(reporter)
        }
    }
}

/**
 * The page's feedback ([toolkit.ui.feedbackKey], and the menu's entry), sent and never kept: a page has nowhere to. It
 * comes from [program] as the program set it ([BugFiling.source]), or else under its name, with the document in front.
 */
@Composable
private fun rememberPageReporter(state: HostDocuments, program: EditorProgram): BugReporter {
    remember(program, state) {
        if (BugFiling.source == null) {
            BugFiling.source = BugSource(
                app = program.id,
                version = program.about?.version ?: "web",
                name = program.name,
                reportsTo = program.reportsTo,
                document = state::feedbackDocument,
                project = { state.front?.file?.shown },
            )
        }
    }
    val scope = rememberCoroutineScope()
    return remember(scope) {
        BugReporter(
            scope, PagePictures::capture, filer = { error("a page keeps no feedback") }, source = { BugFiling.source },
            submitter = { defaultBugSubmitter() },
        )
    }
}

/** What an embedded editor is placed in where there are no windows ([EditorBounds.parent]). */
private const val THE_PAGE = 1L
