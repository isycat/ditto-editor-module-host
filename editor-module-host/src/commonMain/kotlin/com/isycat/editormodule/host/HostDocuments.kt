package com.isycat.editormodule.host

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.SaveType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.ui.follow
import toolkit.appshell.DocumentKind
import toolkit.appshell.OpenDocuments
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.files.fileNameMatches
import toolkit.files.shown
import toolkit.files.unflushed
import toolkit.text.loc

/** Where a program asks which file to open or to save to: the frame's in the window in use, a program's own way, or a test's answers. */
interface HostDialogs {
    /** The file to open, starting in [directory] where there is one; null if none was chosen. */
    suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath?

    /** The file to save to, [suggested] at first; null if none was chosen. */
    suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath?

    /**
     * Where to save, and as which of [types], [type] at first; null if none was chosen. Dialogs that show no types ask for a
     * file with an ending of any of them, and tell which it is by its ending.
     */
    suspend fun saveAs(title: String, suggested: FilePath, types: List<SaveType>, type: SaveType): SaveChoice? {
        val patterns = if (type.directory) listOf("*") else types.flatMap { it.extensions }.distinct().map { "*.$it" }
        val file = saveFile(title, suggested, patterns, type.name.loc) ?: return null
        return SaveChoice(file, types.firstOrNull { it.names(file) } ?: type)
    }

    /** The directory to work in, starting in [directory] where there is one; null if none was chosen, as dialogs that ask none choose. */
    suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? = null
}

/** Where a document is to be saved, and as which of its type's [FileDocumentType.saveTypes]. */
class SaveChoice(val file: FilePath, val type: SaveType)

/**
 * The documents a program's window holds: those open, in their tabs' order, the one in [front] (none shows the
 * program's start), the one Close or Quit is asking about ([asking]), what went wrong last ([problem]), and the files
 * opened lately ([recent]). Files open as the [FileDocumentType]s its modules add ([extensions]): the first that names a
 * file's extension and opens it, else one that takes any file. Opening a file open already brings it forward; Save asks
 * where for a document never saved, and writes what the document's [EditorDocument.snapshot] took; closing one with work
 * unsaved asks first, and quitting asks once about every one unsaved: the tabs and the asking are the shell's own
 * ([OpenDocuments]), as every program's on the host.
 */
open class HostDocuments(
    /** The program's name, as its messages say it: "Notes opens .note files". */
    val programName: String,
    /** What the program's modules added: its file types and services. */
    val extensions: HostExtensions,
    /** Where it says what went wrong. */
    val log: Log,
    private val dialogs: HostDialogs,
    /**
     * What its work runs in, on the interface's thread. Ended without [quit], as by a program that opens another project in
     * place of this one, it has nothing that outlives it hold the documents.
     */
    internal val scope: CoroutineScope,
    /** Where it keeps the files opened lately, and its documents their own choices, or nowhere. */
    private val preferences: Preferences? = null,
    /**
     * What the person chose for every program: their keys, which its menus, tips and documents name, and the interface's
     * size; each key's defaults where none are kept.
     */
    val settings: HostSettings<Command> = HostSettings(null, Command.STANDARD, EditorProgram.SCOPES),
    /** What Quit does once nothing unsaved is left. */
    private val onQuit: () -> Unit = {},
    /**
     * The platform it runs on: its files, where they are read and written (off the interface's thread, one at a time,
     * so a file that takes long to read or write never holds the window; a test's own, at once), its file manager.
     */
    val platform: HostPlatform = systemHost,
    /** Where unsaved work is kept against a crash ([keepUnsaved]), or nowhere. */
    private val recovery: DocumentRecovery? = null,
    /**
     * Whether New makes a document at once, of the first file type that makes one, as a text editor's New makes an
     * empty file; else New shows the program's start, where a new document is chosen.
     */
    val newMakesDocument: Boolean = false,
    /**
     * Whether a file opened while the program works in no directory, with nothing else open, has it work in the file's
     * directory from then on ([openDirectory]), as an IDE opened on one file does.
     */
    private val worksWhereOpened: Boolean = false,
    /**
     * The directory a file opened so works in ([worksWhereOpened]): its own directory, unless the program knows better,
     * as an IDE opens a source file with its build's root. Called off the interface's thread, where it may read the disk.
     */
    private val directoryOf: (FilePath) -> FilePath? = { it.parent },
) {
    /** Where a file is read and made into a document, or a document written and the files opened lately kept ([HostPlatform.opening]). */
    internal val opensOn: kotlin.coroutines.CoroutineContext get() = platform.opening

    /**
     * The directory the program works in ([openDirectory]), whose files its documents and panels work with; null while it
     * works on single files.
     */
    var workspace: FilePath? by mutableStateOf(null)
        private set

    /**
     * What its documents have to work with: its log, preferences, keys and documents, its modules' services, and the
     * [workspace]. One for each directory opened: another directory opened, the last one's is closed with what it shared.
     */
    var documentContext: HostContext by mutableStateOf(HostContext(this, preferences, settings.keymap, null))
        private set

    /**
     * What its modules' documents and panels are given to work with: [documentContext] itself, or a program's wider
     * context over it, as a game editor's gives its project and engine too and does what the host's does through it.
     */
    open val moduleContext: com.isycat.editormodule.extension.DocumentContext get() = documentContext

    /**
     * Runs [command] where it is the program's own, acting whatever document is in front, as a game editor's Play does:
     * asked before the document in front of a command the host does not run itself; whether it ran it. None by default.
     */
    open fun runs(command: Command): Boolean = false

    /**
     * What [command], one of the program's own, does as a modifier key it is bound to alone goes down and ends, where it
     * tells a tap from holding it: asked in place of [runs], which any other key goes to. Null, the default, for one that
     * [runs] as such a key is let go with nothing else pressed.
     */
    open fun holdOf(command: Command): toolkit.appshell.keys.KeyHold? = null

    /**
     * Whether the last press in the window was in the document in front, which its editing keys then reach; a press
     * elsewhere, in a panel, takes them from it, as a press in it or its coming forward gives them back. One on the
     * window's search box or menu leaves them where they are.
     */
    var keysToFront: Boolean by mutableStateOf(true)

    /** Whether the document in front hears its editing keys now: after a press in it, or always where it is edited beside ([EditorDocument.editedBeside]). */
    val frontTakesKeys: Boolean get() = keysToFront || front?.editedBeside == true

    /**
     * The host's own commands the program runs in place of the host ([runs]), as a game editor's New makes a new
     * environment rather than showing a start: its menu's rows for them say them in the program's words, as its keymap
     * has them. None by default.
     */
    open val ownCommands: Set<Command> get() = emptySet()
    /** The tabs, their windows and the save prompt's question, as every program has them. */
    val open = OpenDocuments(object : DocumentKind<EditorDocument> {
        override fun title(document: EditorDocument) = document.title
        // A document never saved has nothing to save until something is put in it: as empty as it began, it closes without asking.
        // Work a crashed run left is in no file either, though nothing was typed in it since.
        override fun unsaved(document: EditorDocument) = document.dirty || recovered.any { it === document }
        override fun save(document: EditorDocument, then: () -> Unit) = this@HostDocuments.save(document, then)
        override fun discard(document: EditorDocument) = document.discard()
        override fun settle(documents: List<EditorDocument>, then: () -> Unit) = this@HostDocuments.settle(documents, then)
        override fun closing(document: EditorDocument) {
            noteClosing(document)
            uncover(document)
        }
        override fun covers(document: EditorDocument) = document.coversWindow
        override fun sameWork(one: EditorDocument, other: EditorDocument) = this@HostDocuments.sameWork(one, other)

        override fun closed(document: EditorDocument) {
            recovered.removeAll { it === document }
            val others = views.remove(document)
            leavesNotices(document, others?.firstOrNull { it !== document })
            others?.let { shared ->
                shared.remove(document)
                // Its work goes on in the other view, whose own copy is kept from now on.
                if (shared.isNotEmpty()) keepUnsaved()
            }
            pinnedDocuments.remove(document)
            openedBy.removeAll { it.document === document }
            settling.remove(document)
            unsettled.remove(document)
            docks.closed(document)
            forgetKept(document)
            locked(typed) { typed.removeAll { it.first === document } }
            runCatching { document.close() }.onFailure { log.warning("${document.title} did not close cleanly: ${it.message}") }
            left(document)
        }
    })

    /** Where the modules' panels dock round the documents in the main window ([HostDocks]). */
    val docks = HostDocks(extensions.panels.map(::HostPanel), { worksOn }, preferences) { middle.takeIf { active == null } }

    /** Where the modules' panels work: the documents, and the one in front. */
    val panelPlace = HostPanelPlace(this).also { docks.place = it }

    /** The actions of the panels that show ([HostDocks.showing]), whose keys act wherever the keyboard is ([EditorPanel.keyActions]). */
    val panelActions: List<toolkit.appshell.keys.KeyAction> get() {
        val designer = worksOn?.let(docks::designerOf)
        return docks.showing().flatMap { it.panel.keyActions(if (it == designer) designPlace else panelPlace) }
    }

    /** Where a panel designing the document in front works, in the middle in its place ([EditorPanel.designs]). */
    val designPlace = HostPanelPlace(this, inMiddle = true)

    /** As [designPlace], for a panel designing [document] on the side not in use of a window that shows two ([splitOf]). */
    fun designPlaceOf(document: EditorDocument): HostPanelPlace = if (document === worksOn) designPlace else HostPanelPlace(this, inMiddle = true) { document }

    /** Every document open, whichever window shows it. */
    val documents: androidx.compose.runtime.snapshots.SnapshotStateList<EditorDocument> get() = open.documents

    /**
     * The documents the program keeps open itself ([pin]), as a game editor its environment: first among the tabs, with
     * no close button, closed by neither Close, a module nor a change of workspace; saved, asked about and kept against a
     * crash as any other. The program closes one itself through [open]'s `drop`.
     */
    val pinned: List<EditorDocument> get() = pinnedDocuments

    private val pinnedDocuments = mutableStateListOf<EditorDocument>()

    /** Keeps [document] open from now on ([pinned]), its tab after those pinned before it, wherever the person moved them, and shows it. */
    fun pin(document: EditorDocument) {
        show(document)
        if (document in pinnedDocuments) return
        documents.remove(document)
        documents.add(documents.indexOfLast { it in pinnedDocuments } + 1, document)
        pinnedDocuments += document
    }

    /** Whether [document] closes when asked: not one the program keeps open ([pinned]). */
    fun closes(document: EditorDocument): Boolean = document !in pinnedDocuments

    /** The files being opened now, each showing as a tab that says so until its document shows or it says why not. */
    val opening = mutableStateListOf<FilePath>()

    /**
     * The program's documents over its windows: the main one, and those tabs were dragged out to, each with its document in
     * front; [documents] holds every document open, whichever window shows it.
     */
    val windows get() = open.windows

    /** The window in use, the one the person last turned to, whose document in front the program's commands act on; null for the main one. */
    var active: toolkit.ui.TabWindow<EditorDocument>?
        get() = open.active
        set(value) {
            open.active = value
        }

    /** The document showing in the window in use ([active]), or null for the program's start there. */
    var front: EditorDocument?
        get() = open.front
        set(value) {
            open.front = value
        }

    /**
     * The panel docked in the middle ([com.isycat.editormodule.extension.PanelSide.MIDDLE]) the main window shows while
     * no document is in front of it, as a view the program always has; null where it shows the program's start. The first
     * panel docked there at first.
     */
    var middle: HostPanel? by mutableStateOf(docks.active[Dock.CENTER])
        private set

    /** Shows [panel], one docked in the middle, in front of the main window's middle, which comes into use. */
    fun showPanel(panel: HostPanel) {
        require(panel.document) { "${panel.name} docks beside the documents, not among them" }
        docks.show(panel)
        active = null
        front = null
        middle = panel
        problem = null
        followEditor()
    }

    /** Lays the panels out as the editor in front of the main window left them ([HostDocks.follow]). */
    private fun followEditor() {
        val document = open.windows.mainFront
        docks.follow(document?.let(HostDocks::editorOf) ?: middle?.let { "panel ${it.name}" }, document)
    }

    /**
     * The document the window in use works on: the one in [front], or, where that covers the window, as Preferences does,
     * the one the main window had in front before it, which its panels stay beside.
     */
    val worksOn: EditorDocument? get() = front.let { if (it?.coversWindow == true) worksOnIn(null) else it }

    /** As [worksOn], the document of [window], the main one for null; another that shows Preferences, or what else covers a window, works on none. */
    fun worksOnIn(window: toolkit.ui.TabWindow<EditorDocument>?): EditorDocument? = frontOf(window).let { shown ->
        if (shown?.coversWindow != true) shown else if (window == null) windows.underIn(null) else null
    }

    /**
     * Has what [document] covers in front again, as it closes. In the main window alone, as another may be in use; where
     * what it covered has closed, a tab beside it comes.
     */
    private fun uncover(document: EditorDocument) {
        if (document.coversWindow && windows.mainFront === document) windows.mainFront = windows.underIn(null)
    }

    /** Turns from what covers the window in front, as Preferences, to what it covers. */
    internal fun leaveCovering() {
        if (front?.coversWindow != true) return
        active = null
        worksOnIn(null)?.let(::show) ?: run { front = null }
    }

    init {
        preferences?.read(SPLIT)?.trim()?.toFloatOrNull()?.takeIf { it > 0f && it < 1f }?.let { windows.splitOf(null).share = it }
        open.windows.mainHolds = { docks.tabs.getValue(Dock.CENTER).isNotEmpty() }
        open.windows.mainFrontChanged = { shown ->
            if (shown?.coversWindow != true) followEditor()
        }
    }

    /** The document showing in [window], the main one for null. */
    fun frontOf(window: toolkit.ui.TabWindow<EditorDocument>?): EditorDocument? = open.frontOf(window)

    /** The documents [window] shows as tabs, the main one's for null, in their tabs' order. */
    fun documentsIn(window: toolkit.ui.TabWindow<EditorDocument>?): List<EditorDocument> = open.documentsIn(window)

    /** The documents with work unsaved that closing one or quitting asks about, and what follows once it is answered. */
    val asking: OpenDocuments.Asking<EditorDocument>? get() = open.asking

    /** What went wrong last, shown until it is put away or something else is done. */
    var problem: String? by mutableStateOf(null)

    private var warned: String? by mutableStateOf(null)

    /** Whether [problem] is only worth knowing ([warn]): nothing has failed. */
    val problemWarns: Boolean get() = problem != null && problem == warned

    /** Has [problem] say [message], which is worth knowing and no failure. */
    fun warn(message: String) {
        warned = message
        problem = message
    }

    /**
     * What the program tells the person over its main window ([toolkit.ui.Notice]), as an export under way and what came
     * of it: it shows while no [problem] does, until it is put away or goes by itself.
     */
    var notice: toolkit.ui.Notice? by mutableStateOf(null)

    /** A [notice] told [from] a document, or from none; [work], as an export, was under way as it was told. */
    private class Told(val notice: toolkit.ui.Notice, val from: EditorDocument?, val work: Boolean)

    // A document tells from whatever thread it saves on.
    private var said: List<Told> by toolkit.text.processStateOf(emptyList())

    /**
     * The notice that shows over [window], the main one for null, of those told ([tell]): the last one from no document, from
     * one that shows there, or of work begun in any there, which stays over the other tabs until what came of it is put away.
     */
    fun told(window: toolkit.ui.TabWindow<EditorDocument>?): toolkit.ui.Notice? = said.lastOrNull { told ->
        val from = told.from
        // One that is not open, as it closed before it told, is nobody's to come back to.
        if (from == null || from !in documents) window == null
        else windows.windowOf(from) === window && (told.work || told.notice.progress != null || showsIn(from, window))
    }?.notice

    /** Whether [window] shows [document] now, on the one side it has or on either of two. */
    private fun showsIn(document: EditorDocument, window: toolkit.ui.TabWindow<EditorDocument>?): Boolean {
        val split = splitOf(window)
        return frontOf(window) === document || split.split && (split.frontOf(false) === document || split.frontOf(true) === document)
    }

    private val telling = Any()

    /**
     * Has [notice] show while the window shows [from], over the main one for null, in place of the one told last from there
     * ([com.isycat.editormodule.extension.DocumentContext.tell]). From any thread.
     */
    fun tell(notice: toolkit.ui.Notice, from: EditorDocument? = null) = locked(telling) {
        said = said.filter { it.from !== from } + Told(notice, from, work = notice.progress != null)
    }

    /** Puts [notice] away, showing or not ([tell]). From any thread. */
    fun putAway(notice: toolkit.ui.Notice) = locked(telling) { said = said.filter { it.notice !== notice } }

    /** [document] has closed: what it told goes with it, but to [other], another view of the same, where there is one; work under way stays. */
    private fun leavesNotices(document: EditorDocument, other: EditorDocument?) = locked(telling) {
        said = said.mapNotNull { told ->
            when {
                told.from !== document -> told
                other != null && said.none { it.from === other } -> Told(told.notice, other, told.work)
                told.notice.progress != null -> told
                else -> null
            }
        }
    }

    /**
     * What the program is still opening, as its window says it ("the project"), while what the window shows is not
     * there yet: a project being read as the window opens, so that the window need not wait for it. Until it is null
     * again nothing the person does reaches the program or its documents ([takesInput]): no key, no command, no result
     * of quick search, no press, no file dropped. The window itself stays the person's: moved, put away and closed as ever. Null otherwise.
     */
    var waitingFor: String? by mutableStateOf(null)

    /** Whether what the person does reaches the program now: not while it still opens what it shows ([waitingFor]). */
    val takesInput: Boolean get() = waitingFor == null

    /** Whether the program's menu, behind the hamburger at the start of its tab bar, is open. */
    var menuOpen by mutableStateOf(false)

    /** Preferences' tab, open or not. */
    private val preferencesTab: PreferencesDocument = PreferencesDocument({ preferencesOpen = false }, PreferencesSteps()) {
        preferencesFirst = null
        preferencesListed = true
    }

    /**
     * Whether Preferences is open, in a tab of its own (the standard look's hostPreferencesPages). Closed, however that
     * is asked, what they cover is in front again, not the tab beside them; they open next at their first page.
     */
    var preferencesOpen: Boolean
        get() = preferencesTab in documents
        set(open) {
            if (open) return show(preferencesTab)
            this.open.drop(preferencesTab)
        }

    /** The page Preferences shows, by its id or title: as [openPreferences] asked, then as the person turned to; the first where null. */
    var preferencesFirst: String? by mutableStateOf(null)
        private set

    /**
     * Whether Preferences shows the list of its pages rather than one of them, where it has room for one alone
     * ([preferencesOneAtATime]): first, unless it is opened at a page.
     */
    var preferencesListed: Boolean by mutableStateOf(true)

    /** Whether Preferences has room for the list of its pages or for a page, not both: said by what shows it. Back then goes from the page to the list. */
    var preferencesOneAtATime: Boolean by mutableStateOf(false)

    /** Back from the page that took the list's place to the list, and Forward to it again. */
    private inner class PreferencesSteps : toolkit.ui.BackForward {
        override fun back(): Boolean = (preferencesOneAtATime && !preferencesListed).also { if (it) preferencesListed = true }

        override fun forward(): Boolean = (preferencesOneAtATime && preferencesListed && preferencesFirst != null).also { if (it) preferencesListed = false }
    }

    /** Shows Preferences, turned to the page [page] names, by its id or title; where null, to the page it shows, the first as it opens. */
    open fun openPreferences(page: String? = null) {
        if (page != null) {
            preferencesFirst = page
            preferencesListed = false
        }
        show(preferencesTab)
    }

    /** Preferences, open, turns to its page [page]. */
    fun turnPreferences(page: String) {
        preferencesFirst = page
    }

    /** Whether the keyboard shortcuts window is open (the standard look's ShortcutsWindow). */
    var shortcutsOpen by mutableStateOf(false)

    /** Whether what the program is shows over its window ([EditorProgram.about]). */
    var aboutOpen by mutableStateOf(false)

    /** Opens the feedback card over the window in use, as its key does; null where the program takes no feedback. The window sets it. */
    var feedback: (() -> Unit)? by mutableStateOf(null)

    /**
     * The entries of the program's menu whose submenus show as the menu opens, by their labels, the menu's first and that
     * submenu's next, as a tour opens them; none where empty.
     */
    var submenusOpen by mutableStateOf<List<String>>(emptyList())

    private val filesLately = recentFiles(RECENT_KEY)
    private val directoriesLately = recentFiles(RECENT_DIRECTORIES_KEY)

    /** The files opened or saved lately, the latest first, those still there. */
    val recent: List<FilePath> get() = filesLately.there

    /** As [recent], with those no longer there among them ([lookForRecent]), as a start page shows them. */
    val recentKept: List<RecentFile> get() = filesLately.all

    /** Work a run that crashed or was killed left unsaved, offered back until it is opened or let go; read as the program starts. */
    var leftUnsaved: List<DocumentRecovery.Kept> by mutableStateOf(emptyList())
        private set

    /**
     * Work a program keeps against a crash in its own way, as a document whose work is more than one file, offered back
     * with [leftUnsaved] in the same place, until opened or let go ([offerLeft]).
     */
    class LeftWork(val title: String, val open: () -> Unit, val letGo: () -> Unit)

    /** The program's own left work ([offerLeft]) offered back beside [leftUnsaved]. */
    var leftOwn: List<LeftWork> by mutableStateOf(emptyList())
        private set

    /** Offers [work], which the program kept itself against a crash, back with the rest left unsaved. */
    fun offerLeft(work: LeftWork) {
        leftOwn = leftOwn + work
    }

    /** Stops offering [work], as when the program's own work went another way (the document it belongs to left). */
    fun withdrawLeft(work: LeftWork) {
        leftOwn = leftOwn - work
    }

    /** The titles of all the work left unsaved and offered back, the host's then the program's own. */
    val leftTitles: List<String> get() = leftUnsaved.map { it.title } + leftOwn.map { it.title }

    /** Whether this run has queued or written any recovery copy that should be cleaned up if recovery is turned off. */
    private var keptAny = false

    /**
     * What stops these documents hearing of the choice to keep unsaved work, which the settings, shared by every window,
     * would hold them by. Run as the program quits, and as [scope] ends without it, on whatever thread that is: the
     * documents of a project closed for another are held by nothing that outlives them. Where a failure ended [scope], the
     * program ends with it: the recovery still knows which copy is whose, for [keepAfterFailure] to write over.
     */
    private val stopListeningRecovery: () -> Unit = recovery?.let(::listenForRecovery) ?: {}

    private fun listenForRecovery(recovery: DocumentRecovery): () -> Unit {
        val stop = settings.interfaceSettings.onKeepUnsavedWorkChanged { keep -> if (!keep && scope.isActive) clearKeptUnsaved() }
        val ending = scope.coroutineContext[Job]?.invokeOnCompletion { cause ->
            stop()
            if (generateSequence(cause) { it.cause }.take(CAUSES).any { it !is kotlinx.coroutines.CancellationException }) return@invokeOnCompletion
            for (document in documents.toList()) recovery.leave(document)
        }
        return {
            stop()
            ending?.dispose()
        }
    }

    init {
        if (recovery != null) scope.launch {
            leftUnsaved = withContext(opensOn) { runCatching { recovery.left() }.getOrDefault(emptyList()) }
        }
    }

    /** Deletes every copy this run has kept so far, as when keeping unsaved work is turned off in Preferences. */
    private fun clearKeptUnsaved() {
        val recovery = recovery ?: return
        if (!keptAny) return
        keptAny = false
        for (document in documents.toList()) recovery.forget(document)
        tidy("this run's kept work") { recovery.close() }
    }

    /**
     * Keeps each open document's unsaved work against a crash: written as its Save would write it, off the interface's
     * thread, into this run's recovery directory, with the file it saves to. Called every so often while the program runs. A
     * document never saved and never edited (a new plant as it started) keeps nothing: it has nothing to lose, and one
     * with nothing unsaved any more, however it was saved or undone, lets go of the copy it had. Nor does
     * one that refuses automatic saves ([EditorDocument.canAutoSave]), one whose file is very large
     * ([DocumentRecovery.tooLarge]), or any document when keeping unsaved work is turned off in [settings]
     * ([HostSettings.keepUnsavedWork]). Each is kept as its type's, in its type's own form, which opens it again.
     */
    fun keepUnsaved() {
        keeping()
    }

    /**
     * Keeps each open document's unsaved work ([keepUnsaved]) and where the panels stand, and returns once it is written:
     * whether all of it was. For a program its system ends (a log-off, a shutdown), with no time to ask the person: it ends
     * without [quit], so that the work is offered back at the next start. On the interface's thread.
     */
    suspend fun keepForSystemEnd(): Boolean {
        docks.keep()
        return keeping().awaitAll().all { it }
    }

    /**
     * Keeps each open document's unsaved work ([keepUnsaved]) and where the panels stand as a failure of the interface ends
     * the program, and returns once it is written: whether all of it was. The work is offered back at the next start. It
     * works where [scope] has ended with the failure, as it has by the time a program hears of it, and a document that
     * fails as it is kept keeps none of the others from it. On the interface's thread; `runEditor` does it by itself.
     */
    suspend fun keepAfterFailure(): Boolean {
        runCatching { docks.keep() }.onFailure { log.warning("Could not keep where the panels stand: ${it.message}") }
        // Its own, as [scope] has ended; nothing waits for what it still writes once the caller waits no longer.
        val writer = kotlinx.coroutines.SupervisorJob()
        val kept = keeping(CoroutineScope(writer)).awaitAll().all { it }
        // The copies of what is clean again, going meanwhile.
        for (rest in writer.children.toList()) rest.join()
        return kept
    }

    /**
     * The documents whose unsaved work [keepForSystemEnd] would not keep, as [keepUnsaved] says of each: what a program its
     * system asks before ending it has to ask the person about. On the interface's thread.
     */
    suspend fun lostAtSystemEnd(): List<EditorDocument> = works().filter { document ->
        val recovery = recovery
        hasUnsavedWork(document) && (
            recovery == null || !settings.keepUnsavedWork || !document.canAutoSave ||
                !document.untitled && recovery.tooLarge(fileOf(document)) || document.crashCopy() == null
            )
    }

    /** Whether [document] has work to keep: a new one never edited has none. */
    private fun hasUnsavedWork(document: EditorDocument): Boolean =
        document.dirty || (document.untitled && (document.undo?.canUndo == true || recovered.any { it === document }))

    /** [keepUnsaved], each copy's writing as it goes in [writer]: whether it was kept. */
    private fun keeping(writer: CoroutineScope = scope): List<Deferred<Boolean>> {
        val recovery = recovery ?: return emptyList()
        // Ended, they keep nothing more: nothing could be written, and the recovery would hold them ([stopListeningRecovery]).
        if (!writer.isActive) return emptyList()
        if (!settings.keepUnsavedWork) {
            clearKeptUnsaved()
            return emptyList()
        }
        val writing = ArrayList<Deferred<Boolean>>()
        for (document in works()) {
            // After a failure, a document may be what failed.
            runCatching { keeping(document, recovery, writer) }
                .onSuccess { it?.let(writing::add) }
                .onFailure { failure ->
                    if (writer === scope) throw failure
                    log.warning("Could not keep ${document::class.simpleName}'s unsaved work: ${failure.message}")
                    writing += kotlinx.coroutines.CompletableDeferred(false)
                }
        }
        return writing
    }

    /** Keeps [document]'s unsaved work, written in [writer]; null where it has none to keep, or is not kept. */
    private fun keeping(document: EditorDocument, recovery: DocumentRecovery, writer: CoroutineScope): Deferred<Boolean>? {
        if (!document.canAutoSave) return null
        val untitled = document.untitled
        if (!hasUnsavedWork(document)) {
            // Clean again, by undoing or a save of its own: an older copy would be offered back over its file. One
            // being saved may call itself clean before it is, and has its copy until that has gone well.
            if (!unsaved(document) && saving.none { sameWork(it, document) }) forgetKept(document, writer)
            return null
        }
        val file = fileOf(document)
        val save = document.crashCopy() ?: return null
        // In its type's own form, which holds all of it, whichever its file is in.
        val copy = recovery.copyOf(document, savedAs(document) ?: file.extension.ifEmpty { "copy" })
        val title = document.title
        val type = typeOf(document)?.id
        keptAny = true
        return writer.async(opensOn) {
            runCatching {
                if (!settings.keepUnsavedWork) return@runCatching
                if (!untitled && recovery.tooLarge(file)) return@runCatching
                copy.parent?.let { platform.files.makeDirectories(it) }
                // Written over and over: what a crash of the program loses nothing of need not wait for the disk.
                save.write(documentContext.files.unflushed(), copy)
                recovery.noted(copy, if (untitled) null else file, title, type)
            }.onSuccess { keepFailed = false }.onFailure { failure ->
                log.warning("Could not keep $title's unsaved work: ${failure.message}")
                // Said once, until keeping works again, not each time it is tried.
                if (!keepFailed) {
                    keepFailed = true
                    val why = platform.reason(failure) ?: failure::class.simpleName
                    scope.launch { problem = "Unsaved work can't be kept against a crash ({why}). Save your work to keep it safe.".loc("why" to why) }
                }
            }.isSuccess
        }
    }

    /** Whether keeping unsaved work failed the last time it was tried, so the problem is said once. */
    @kotlin.concurrent.Volatile private var keepFailed = false

    /** Runs [block] on the files' thread, a failure logged, never thrown: what recovery deletes is no reason to stop. */
    private fun tidy(what: String, within: CoroutineScope = scope, block: suspend () -> Unit) {
        within.launch(opensOn) { runCatching { block() }.onFailure { log.warning("Could not delete $what: ${it.message}") } }
    }

    /** Documents opened from work a crashed run left, kept again until saved, though nothing is undone or redone in them yet. */
    private val recovered = mutableStateListOf<EditorDocument>()

    /** Opens the work [leftUnsaved] offers (and the program's own, [leftOwn], as it opens it), each as a document never saved, Save asking where, starting where it was. */
    fun openLeftUnsaved() {
        val offered = leftUnsaved
        leftUnsaved = emptyList()
        val own = leftOwn
        leftOwn = emptyList()
        for (work in own) work.open()
        scope.launch {
            // Taken for this run alone: another started at once and offered the same opens only what it took first.
            val kept = recovery?.let { recovery -> withContext(opensOn) { runCatching { recovery.claim(offered) }.getOrDefault(emptyList()) } } ?: offered
            // What does not open is said once all is open: showing each document clears what was said before it.
            val failed = ArrayList<String>()
            for (left in kept) {
                val document = try {
                    withContext(opensOn) { recover(left) }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    // Kept where the person can find it, not deleted with the work that opened.
                    val aside = recovery?.let { recovery -> withContext(opensOn) { runCatching { recovery.setAside(left) }.getOrNull() } }
                    val why = failure.message ?: failure::class.simpleName
                    failed += if (aside == null) {
                        "{file}'s unsaved work does not open: {why}".loc("file" to left.title, "why" to why)
                    } else {
                        "{file}'s unsaved work does not open: {why}. It is kept at {place}".loc("file" to left.title, "why" to why, "place" to aside.shown)
                    }
                    log.error(failed.last(), failure)
                    continue
                }
                recovered += document
                show(document)
            }
            if (failed.isNotEmpty()) problem = failed.joinToString("; ")
            // Kept as this run's own before the copies it came from go: a crash now loses nothing of it either. Where that
            // fails they stay, offered again should this run crash, and gone with its own as it quits.
            val keptAgain = keeping().awaitAll().all { it }
            if (keptAgain) recovery?.let { recovery -> tidy("the unsaved work opened again") { recovery.release(kept) } }
        }
    }

    /** Lets the work [leftUnsaved] offers go, its files deleted, and the program's own ([leftOwn]). */
    fun letLeftUnsavedGo() {
        val kept = leftUnsaved
        leftUnsaved = emptyList()
        val own = leftOwn
        leftOwn = emptyList()
        for (work in own) work.letGo()
        recovery?.let { recovery -> tidy("the unsaved work let go") { recovery.release(kept) } }
    }

    /** Deletes [document]'s kept work, as it is saved, closed or dropped. */
    private fun forgetKept(document: EditorDocument, within: CoroutineScope = scope) {
        val recovery = recovery ?: return
        val files = recovery.forget(document)
        if (files.isNotEmpty()) tidy("${document.title}'s kept work", within) { recovery.delete(files) }
    }

    /** [document] is closed, whatever closed it. */
    internal open fun left(document: EditorDocument) {}

    /** Has [document], read as one of [type], among those open without showing it, as where another program's window does. */
    internal fun adopt(document: EditorDocument, type: FileDocumentType) {
        typed(document, type)
        if (document !in documents) documents += document
    }

    /** The file types it opens, as its modules added them. */
    private val types: List<FileDocumentType> get() = extensions.files

    /** The extensions it opens and saves, and those it brings in. */
    private val opened: List<String> get() = types.flatMap { it.extensions }.distinct()
    private val brought: List<String> get() = types.flatMap { it.imports }.distinct()

    /** What its dialogs call its files: its one type's name, or the program's files. */
    val filesName: String get() = types.singleOrNull()?.name?.loc ?: "{program} files".loc("program" to programName)

    /** The type each open document is of, as it opened as one, written off the interface's thread; one shown new is of the type naming its file's extension. */
    private val typed = ArrayList<Pair<EditorDocument, FileDocumentType>>()

    private fun typed(document: EditorDocument, type: FileDocumentType) = locked(typed) {
        typed.removeAll { it.first === document }
        typed += document to type
    }

    internal fun typeOf(document: EditorDocument): FileDocumentType? =
        locked(typed) { typed.firstOrNull { it.first === document }?.second } ?: types.singleOrNull() ?: document.file?.let { file -> extensions.typesNaming(file).singleOrNull() }

    /** Shows [document], new, of [type]: what Save as offers it and its crash copies are kept as. */
    fun show(document: EditorDocument, type: FileDocumentType) {
        typed(document, type)
        show(document)
    }

    /** Shows a new document of [type], where it makes one; whether it did. */
    fun new(type: FileDocumentType): Boolean {
        val document = type.new(moduleContext) ?: return false
        show(document, type)
        return true
    }

    /** The extension [document] saves as by default: its type's first. */
    private fun savedAs(document: EditorDocument): String? = typeOf(document)?.extensions?.firstOrNull()

    /**
     * [file] as a document of the first type that names its extension and opens it, else of one taking any file: off the
     * interface's thread. Throws saying why where none does.
     */
    private suspend fun read(file: FilePath): EditorDocument {
        val candidates = typesOpening(file)
        require(candidates.isNotEmpty()) { "$programName opens ${(opened + brought).joinToString(", ") { ".$it" }} files" }
        for (type in candidates) {
            val document = type.open(moduleContext, file) ?: continue
            typed(document, type)
            return document
        }
        throw IllegalArgumentException("no type of file $programName opens takes it")
    }

    /** Work a run that crashed left, as a document of the type it was kept as, else of one naming its file's extension. */
    private suspend fun recover(left: DocumentRecovery.Kept): EditorDocument {
        val kept = types.filter { it.id == left.type }
        for (type in kept.ifEmpty { extensions.typesFor(left.file ?: left.copy) }) {
            val document = type.recover(moduleContext, left.copy, left.file) ?: continue
            typed(document, type)
            return document
        }
        throw IllegalArgumentException("no type of file $programName opens keeps work of it")
    }

    /**
     * Shows [document], in a tab of its own once it is new, in the window in use; one open in another window comes
     * forward there, its window asked to come forward too.
     */
    open fun show(document: EditorDocument) {
        val window = windows.windowOf(document)
        // In sight already on the side not in use: nothing comes forward that would take the keyboard by itself.
        val inSight = document in documents && active === window && splitOf(window).let { it.split && it.inSecond != windows.inSecond(document) && it.frontOf(!it.inSecond) === document }
        open.show(document)
        if (inSight) document.takeKeyboard()
        problem = null
    }

    /** Moves [document] out of its window into a window of its own, opening at [at] on the screen, in use and showing it. */
    fun tearOff(document: EditorDocument, at: androidx.compose.ui.unit.IntOffset?) = open.tearOff(document, at)

    /**
     * Moves [document] into [window], the main one for null, with [index] of that window's other tabs before it,
     * showing there; the window it left shows the tab beside it, or closes, empty.
     */
    fun moveInto(document: EditorDocument, window: toolkit.ui.TabWindow<EditorDocument>?, index: Int) {
        open.moveInto(document, window, index)
    }

    /** As [moveInto], to [window]'s [second] side or its first, where it shows two side by side ([splitOf]). */
    fun moveInto(document: EditorDocument, window: toolkit.ui.TabWindow<EditorDocument>?, index: Int, second: Boolean) {
        open.moveInto(document, window, index, second)
    }

    /** How [window], the main one for null, shows its documents: one, or two side by side. */
    fun splitOf(window: toolkit.ui.TabWindow<EditorDocument>?): toolkit.ui.TabSplit<EditorDocument> = windows.splitOf(window)

    /** The documents of [window]'s [second] side, or of its first, in their tabs' order. */
    fun documentsIn(window: toolkit.ui.TabWindow<EditorDocument>?, second: Boolean): List<EditorDocument> = windows.itemsIn(window, second)

    /**
     * Shows [document] beside the rest of its window, on a second side of its own at the right, in use there. That side goes
     * again as its last document closes or leaves it, and so does the first. Not where its window shows two already, nor
     * where nothing would be left beside it; whether it did.
     */
    fun split(document: EditorDocument): Boolean = open.split(document).also { if (it) problem = null }

    /** The views open of each document shown more than once ([EditorDocument.anotherView]), by each of them, the first opened first. */
    private val views = HashMap<EditorDocument, MutableList<EditorDocument>>()

    /** Whether [one] and [other] are views of one and the same document, or one of them. */
    fun sameWork(one: EditorDocument, other: EditorDocument): Boolean = one === other || views[one]?.any { it === other } == true

    /** Every view open of the document [document] is one of, itself alone where it is the only one. */
    private fun viewsOf(document: EditorDocument): List<EditorDocument> = views[document]?.toList() ?: listOf(document)

    /** The documents open, each once however many views of it are: the first of them. */
    private fun works(): List<EditorDocument> = documents.filter { viewsOf(it).first() === it }

    /** Whether [document] can show on both sides of its window at once ([showTwice]). */
    fun showsTwice(document: EditorDocument): Boolean = document.anotherView != null && !document.coversWindow

    /**
     * Shows [document] on the other side of its window too, in another view of it ([EditorDocument.anotherView]) with a
     * place of its own, in use there: a second side where its window shows one, else with [index] of that side's tabs before
     * it, or the view that side has already. Whether it did.
     */
    fun showTwice(document: EditorDocument, index: Int = Int.MAX_VALUE): Boolean {
        if (document !in documents || !showsTwice(document)) return false
        val window = windows.windowOf(document)
        val second = windows.inSecond(document)
        if (splitOf(window).split) documentsIn(window, !second).firstOrNull { sameWork(it, document) }?.let { there ->
            show(there)
            return true
        }
        val view = document.anotherView?.invoke() ?: return false
        val shared = views.getOrPut(document) { mutableListOf(document) }
        shared += view
        views[view] = shared
        locked(typed) { typed.firstOrNull { it.first === document }?.second }?.let { typed(view, it) }
        if (recovered.any { it === document }) recovered += view
        if (previewing === document) previewing = null
        open.showBeside(document, view, index)
        problem = null
        return true
    }

    /** Keeps the first side's part of the main window for the program's next run, once the edge between its sides was dragged. */
    fun keepSplit() {
        runCatching { preferences?.write(SPLIT, windows.splitOf(null).share.toString()) }.onFailure { log.warning("Could not keep where the split stands: ${it.message}") }
    }

    /** [window], the main one for null, has its [second] side in use, or its first: the document in front there is the one keys and commands reach. */
    fun turnTo(window: toolkit.ui.TabWindow<EditorDocument>?, second: Boolean) = windows.turn(window, second)

    /** Closes [window]: its documents go back to the main window, the one it showed showing there. */
    fun closeWindow(window: toolkit.ui.TabWindow<EditorDocument>) = open.closeWindow(window)

    /**
     * Brings forward the tab [step] along from the one in front, round from the last to the first and back, as
     * Ctrl+Alt+Right and Ctrl+Alt+Left do: from the start, the first tab or the last. False with no tab to bring.
     */
    fun cycle(step: Int): Boolean = open.cycle(step).also { if (it) problem = null }

    /**
     * Brings forward the tab used [step] before the one in front, as Ctrl+Tab does, or after it, as Ctrl+Shift+Tab does
     * ([OpenDocuments.alongUsed]): one further each time until the keys are let go ([InputRouter]). False with no tab to bring.
     */
    fun cycleUsed(step: Int): Boolean = open.alongUsed(step).also { if (it) problem = null }

    /** A tab closed: its [file], the [window] it was in, null for the main one, and how many of that window's tabs stood before it. */
    private class ClosedTab(val file: FilePath, val window: toolkit.ui.TabWindow<EditorDocument>?, val index: Int)

    /** The tabs closed that can come back ([reopen]), the last closed last. */
    private val closedTabs = ArrayList<ClosedTab>()

    /** Notes [document], about to go, among the [closedTabs]: one of a file. One never saved has nothing to come back from, as its kept copy goes with it. */
    private fun noteClosing(document: EditorDocument) {
        val file = document.file
        if (document.untitled || file == null || document is PreferencesDocument || viewsOf(document).size > 1) return
        closedTabs.removeAll { it.file == file }
        val window = windows.windowOf(document)
        closedTabs += ClosedTab(file, window, documentsIn(window).indexOf(document))
        if (closedTabs.size > CLOSED_KEPT) closedTabs.removeAt(0)
    }

    /**
     * Brings back the tab closed last, where it stood, as its file now is; the next time the one closed before it. One
     * open again, or whose file is gone, is passed over; a document never saved is not among them. False with none left.
     */
    fun reopen(): Boolean {
        val tab = generateSequence { closedTabs.removeLastOrNull() }.firstOrNull { openOf(it.file) == null && it.file !in opening } ?: return false
        scope.launch {
            val there = withContext(opensOn) { runCatching { platform.files.kind(tab.file) != null }.getOrDefault(true) }
            if (!there) {
                reopen()
                return@launch
            }
            if (tab.window == null || tab.window in windows.windows) active = tab.window
            open(tab.file) { document ->
                val order = documentsIn(windows.windowOf(document)) - document
                documents.follow(order.toMutableList().apply { add(tab.index.coerceIn(0, size), document) }, document)
            }
        }
        return true
    }

    /**
     * The parts of each of the program's windows that the keyboard goes round ([com.isycat.editormodule.Command.NEXT_AREA]),
     * the main one's under null, as what draws the window gives them while it does.
     */
    val windowAreas: MutableMap<toolkit.ui.TabWindow<EditorDocument>?, WindowAreas> = HashMap()

    /**
     * Back ([back]) or Forward, from the keys or the mouse's side buttons, in one order in every program: the panel the
     * person last pressed in that steps of its own ([toolkit.ui.BackForwardFocus], as a file browser; a press in the
     * document in front ends that), else the document in front's own ([EditorDocument.backForward], its selection), else
     * the tabs as they were turned to ([OpenDocuments.history]). Nothing is ever opened: every step lands on what is open.
     * Whether a step was taken.
     */
    fun step(back: Boolean): Boolean {
        val panel = toolkit.ui.BackForwardFocus.panel
        // Pressed in last ([keysToFront] false), even beside a document its panels edit too ([EditorDocument.editedBeside]).
        if (!keysToFront && panel != null) {
            if (panel.step(back)) return true
        } else if (front?.backForward?.let { steps -> open.stepping(back) { steps.step(back) } } == true) {
            return true
        }
        return (if (back) open.goBack() else open.goForward()).also { if (it) problem = null }
    }

    /** Whether quick search was asked for from a document ([com.isycat.editormodule.extension.DocumentContext.quickSearch]), until its window opens it. */
    var searchAsked: Boolean by androidx.compose.runtime.mutableStateOf(false)

    /**
     * The key scopes on now, the most particular first: the modules' own on now, the document in front's
     * ([EditorDocument.keyScope]), then [KeyScope.EVERYWHERE]. What a key acting in scopes of its own runs in. A program
     * adds its own, as a game editor its tools' while one is chosen.
     */
    open fun keyScopesOn(): List<toolkit.appshell.keys.KeyScope> =
        extensions.keyScopesOn() + listOfNotNull(front?.keyScope) + toolkit.appshell.keys.KeyScope.EVERYWHERE

    /** What quick search opens with typed in its box, as a tour stages a search; taken as it opens. */
    var searchQuery: String by androidx.compose.runtime.mutableStateOf("")

    /**
     * What puts quick search away while a window of the program shows it, set by that window while it does: quick
     * search's own key ([com.isycat.editormodule.Command.QUICK_SEARCH], whatever it is bound to) then puts it away
     * rather than opening it again, as a second press of a toggle does.
     */
    var searchDismiss: (() -> Unit)? = null

    /** Shows the program's start, where a new document begins. */
    open fun showStart() {
        front = null
        if (active == null) middle = null
    }

    /** What New does: a new document at once where the program makes one so ([newMakesDocument]), else its start. */
    open fun newDocument() {
        if (newMakesDocument && extensions.files.any(::new)) return
        showStart()
    }

    /** Shows [file] in the system's file manager, selected in its directory; [problem] says where it could not be. */
    fun reveal(file: FilePath) {
        platform.reveal(file) { why -> problem = why }
    }

    /**
     * Works in [directory] from now on: once every document is saved or let go, as quitting asks, they close and the
     * documents' context is made anew for it ([documentContext]); kept first among the directories opened lately. One
     * the platform may not use ([HostPlatform.allow]) is not worked in, and [problem] says why.
     */
    fun openDirectory(directory: FilePath) {
        // Undispatched, so a browser asks within the click, and a platform with nothing to ask works in it at once.
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { if (allowed(directory)) workIn(directory) }
    }

    /** Whether the platform lets [path] be used, asking the person where it must; [problem] says why not. */
    private suspend fun allowed(path: FilePath): Boolean = try {
        allow(path)
        true
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        problem = "{file} does not open: {why}".loc("file" to path.name, "why" to (failure.message ?: failure::class.simpleName))
        log.error(problem!!, failure)
        false
    }

    /** Has the platform let [path] be used, asking the person where it must; a failure where it may not be. */
    private suspend fun allow(path: FilePath) {
        if (!platform.allow(path)) throw toolkit.files.FileProblem("the browser was not allowed to use it".loc)
    }

    private fun workIn(directory: FilePath) = open.whenSaved {
        val normal = directory
        for (document in documents.toList()) if (closes(document) && document !is PreferencesDocument) open.drop(document)
        closedTabs.clear()
        val last = documentContext
        workspace = normal
        documentContext = HostContext(this, preferences, settings.keymap, normal)
        last.close()
        directoryFiles = emptyList()
        lookForFiles()
        problem = null
        directoriesLately.note(normal)
    }

    /**
     * The [workspace]'s files, as quick search finds them, in path order, but those the person's file view hides (dotfiles,
     * what git ignores: [toolkit.ui.FileVisibility]): read off the interface's thread as the directory opens and each time
     * quick search opens ([lookForFiles]), so it never waits on the disk.
     */
    var directoryFiles: List<FilePath> by mutableStateOf(emptyList())
        private set

    private var looking: kotlinx.coroutines.Job? = null

    /** Reads the [workspace]'s [directoryFiles] again, off the interface's thread; a read of the directory worked in before stops. */
    fun lookForFiles() {
        val directory = workspace ?: return
        looking?.cancel()
        looking = scope.launch {
            val files = platform.filesOf(directory) { isActive }
            if (workspace == directory) directoryFiles = files
        }
    }

    /** Asks which directory to work in, starting at the one worked in, then works in it ([openDirectory]). */
    fun chooseDirectory() {
        scope.launch {
            dialogs.chooseDirectory("Open a directory".loc, workspace ?: recentDirectories.firstOrNull())?.let(::openDirectory)
        }
    }

    /** The directories worked in lately ([openDirectory]), the latest first, those still there. */
    val recentDirectories: List<FilePath> get() = directoriesLately.there

    /** As [recentDirectories], with those no longer there among them ([lookForRecent]), as a start page shows them. */
    val recentDirectoriesKept: List<RecentFile> get() = directoriesLately.all

    private var lookingForRecent: kotlinx.coroutines.Job? = null

    init {
        lookForRecent()
    }

    /**
     * Looks, off the interface's thread, which files and directories opened lately are there: as the program starts, and
     * for a start page as it shows and as its window is used again, as a drive may have come or gone since.
     */
    fun lookForRecent() {
        // One that waits on a network is let finish, not joined by another.
        if (lookingForRecent?.isActive == true) return
        lookingForRecent = scope.launch {
            for (lately in listOf(filesLately, directoriesLately)) lately.look { file ->
                withContext(opensOn) { runCatching { platform.files.kind(file) != null }.getOrDefault(true) }
            }
        }
    }

    /** Takes [file] out of the files opened lately. */
    fun forgetRecent(file: FilePath) = filesLately.forget(file)

    /** Takes [directory] out of the directories worked in lately. */
    fun forgetRecentDirectory(directory: FilePath) = directoriesLately.forget(directory)

    /** Asks where [file], opened lately and missing since, is now; then has that in its place and opens it. */
    fun findRecent(file: FilePath) {
        scope.launch {
            val ending = file.name.substringAfterLast('.', "")
            val now = dialogs.openFile("Find {file}".loc("file" to file.name), stillThereAbove(file), listOf(if (ending.isEmpty()) "*" else "*.$ending"), filesName) ?: return@launch
            filesLately.found(file, now)
            open(now)
        }
    }

    /** Asks where [directory], worked in lately and missing since, is now; then has that in its place and works in it. */
    fun findRecentDirectory(directory: FilePath) {
        scope.launch {
            val now = dialogs.chooseDirectory("Find {file}".loc("file" to directory.name), stillThereAbove(directory)) ?: return@launch
            directoriesLately.found(directory, now)
            openDirectory(now)
        }
    }

    /** The nearest directory over [path] that is there; null where none is, as on a drive that is not connected. */
    private suspend fun stillThereAbove(path: FilePath): FilePath? = withContext(opensOn) {
        generateSequence(path.parent) { it.parent }.toList().firstOrNull { runCatching { platform.files.kind(it) }.getOrNull() == toolkit.files.FileKind.DIRECTORY }
    }

    /**
     * Opens [file], or brings it forward if it is open already; a file that does not read says why in [problem]. A file
     * newly opened takes the preview tab's place where it shows a preview ([previews]), as a tab of its own.
     */
    open fun open(file: FilePath) {
        if (worksWhereOpened && workspace == null && noneOpen && opening.isEmpty()) {
            // Its directory found off the interface's thread, as a program may look at the disk for it ([directoryOf]).
            opening.add(file)
            scope.launch {
                val directory = try {
                    if (!allowed(file)) return@launch
                    withContext(opensOn) { runCatching { directoryOf(file) }.getOrNull() }
                } finally {
                    opening.remove(file)
                }
                if (directory != null && workspace == null && noneOpen && opening.isEmpty()) {
                    if (allowed(directory)) workIn(directory)
                    if (workspace == directory) return@launch open(file)
                }
                openHere(file)
            }
            return
        }
        openHere(file)
    }

    /** Whether no document is open; Preferences is none. */
    private val noneOpen: Boolean get() = documents.all { it is PreferencesDocument }

    /** Opens [file] as [open] does, in whatever directory is worked in now. */
    private fun openHere(file: FilePath) {
        open(file) { opened ->
            val replaced = previewing?.takeIf { it in documents && !edited(it) }
            if (replaced != null && replaced !== opened && replaced in documents) {
                replace(replaced, opened)
                previewing = null
            }
        }
    }

    /** Opens [file] as [open] does, then gives [then] its document, once it shows, unless it was open already. */
    private fun open(file: FilePath, then: (EditorDocument) -> Unit) {
        val normal = file
        openOf(normal)?.let { open ->
            show(open)
            return filesLately.note(if (fileOf(open) == normal) normal else fileOf(open))
        }
        if (normal in opening) return
        opening.add(normal)
        scope.launch {
            // The document's own file, where it says another that is there: a project's directory, opened by a file in it.
            var own: FilePath? = null
            val opened = try {
                withContext(opensOn) {
                    allow(normal)
                    read(normal).also { document ->
                        own = document.file?.takeIf { !document.untitled && it != normal && runCatching { platform.files.kind(it) }.getOrNull() != null && typesOpening(it).isNotEmpty() }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                problem = "{file} does not open: {why}".loc("file" to normal.name, "why" to (failure.message ?: failure::class.simpleName))
                log.error(problem!!, failure)
                // It may be gone, and is then no longer among those that open.
                lookForRecent()
                null
            } finally {
                opening.remove(normal)
            }
            if (opened == null) return@launch
            val before = own?.let(::openOf)
            if (before != null) {
                locked(typed) { typed.removeAll { it.first === opened } }
                runCatching { opened.close() }.onFailure { log.warning("${opened.title} did not close cleanly: ${it.message}") }
            }
            own?.let {
                openedBy.removeAll { by -> by.asked == normal }
                openedBy += OpenedBy(normal, before ?: opened, it)
            }
            show(before ?: opened)
            filesLately.note(own ?: normal)
            if (before == null) then(opened)
        }
    }

    /** A [document] opened by the file [asked], which isn't its own: that is [file]. */
    private class OpenedBy(val asked: FilePath, val document: EditorDocument, val file: FilePath)

    private val openedBy = ArrayList<OpenedBy>()

    /** The types that may open [file], there or not. A project's directory has no ending to be told by. */
    private suspend fun typesOpening(file: FilePath): List<FileDocumentType> =
        if (runCatching { platform.files.kind(file) }.getOrNull() == toolkit.files.FileKind.DIRECTORY) (extensions.typesNaming(file) + types.filter { type -> type.saveTypes.any { it.directory } }).distinct()
        else extensions.typesFor(file)

    /** The document open of [file], where one is, or opened by it. */
    private fun openOf(file: FilePath): EditorDocument? {
        // Of two views of it, the one in use, else the one on the side in use.
        val open = documents.filter { document ->
            !document.untitled && fileOf(document).let { own -> own == file || openedBy.any { it.asked == file && it.document === document && it.file == own } }
        }
        return open.firstOrNull { it === front } ?: open.firstOrNull { windows.windowOf(it) === active && windows.inSecond(it) == splitOf(active).inSecond } ?: open.firstOrNull()
    }

    /** The document in the preview tab ([preview]), which the next file previewed takes over unless it was edited or kept. */
    var previewing: EditorDocument? by mutableStateOf(null)
        private set

    /** Whether [document] shows in the preview tab: [previewing], never edited. */
    fun previews(document: EditorDocument): Boolean = previewing === document && !edited(document)

    private fun edited(document: EditorDocument) = document.dirty || document.undo?.canUndo == true

    /**
     * Opens [file] in the preview tab, as a click on it in a file tree does: the document previewed before closes as it
     * shows, unless it was edited or kept ([keep]). A file open already comes forward as it is.
     */
    open fun preview(file: FilePath) {
        val normal = file
        openOf(normal)?.let { return show(it) }
        open(normal) { opened ->
            // The preview as it stands once this file shows: a file clicked before it, opened since, is the one it takes over.
            val replaced = previewing?.takeIf { it in documents && !edited(it) }
            previewing = opened
            if (replaced != null && replaced !== opened && replaced in documents) open.drop(replaced)
        }
    }

    /** Makes [file]'s preview tab one of its own, as a double click on the file does. */
    fun keep(file: FilePath) {
        if (previewing?.file == file) previewing = null
    }

    /** Puts [with] where [document] is among the tabs, showing, and closes [document], its unsaved changes dropped. */
    open fun replace(document: EditorDocument, with: EditorDocument) {
        val at = documents.indexOf(document)
        if (previewing === document) previewing = with
        open.drop(document)
        // Its tab stays, with another document: nothing to bring back.
        document.file?.let { file -> closedTabs.removeAll { it.file == file } }
        show(with)
        if (at >= 0 && documents.remove(with)) documents.add(at.coerceAtMost(documents.size), with)
    }

    /**
     * Opens each of [files] dropped on the window that the program opens or brings in, as Open does; says in [problem] why
     * none would, where none does. How many it opens.
     */
    fun openDropped(files: List<FilePath>): Int {
        val taken = files.filter { extensions.typesFor(it).isNotEmpty() }
        if (taken.isEmpty()) {
            problem = "{program} opens {types} files: {dropped} is none of them".loc(files.size, "{program} opens {types} files: {dropped} are none of them", "program" to programName, "types" to (opened + brought).joinToString(", ") { ".$it" }, "dropped" to files.joinToString { it.name })
            return 0
        }
        taken.forEach(::open)
        return taken.size
    }

    /**
     * Those of [files], dropped on a window with [on] in front, that [on] is asked to take ([EditorDocument.dropped]): the
     * ones of its [EditorDocument.dropPatterns], but none where the program opens another of them. By their names alone.
     */
    fun offered(files: List<FilePath>, on: EditorDocument? = front): List<FilePath> {
        if (on == null || !takesInput) return emptyList()
        val (its, others) = files.partition { fileNameMatches(it.name, on.dropPatterns) }
        return if (others.any { extensions.typesFor(it).isNotEmpty() }) emptyList() else its
    }

    /**
     * Gives [files] dropped on a window to [on], the document in front there, where it takes them ([offered]); otherwise
     * opens them ([openDropped]). Whether anything came of them.
     */
    fun dropped(files: List<FilePath>, on: EditorDocument? = front): Boolean {
        val its = offered(files, on)
        return its.isNotEmpty() && on!!.dropped(its) || openDropped(files) > 0
    }

    /** Asks which of the program's files to open, then opens it. */
    open fun chooseFile() {
        scope.launch {
            val directory = worksOn?.let { fileOf(it).parent } ?: recent.firstOrNull()?.parent
            // One that takes any file names none: the dialog then shows all, and has the named ones as a kind to choose.
            val named = (opened + brought).map { "*.$it" }
            val patterns = if (named.isEmpty() || types.any { it.extensions.isEmpty() }) listOf("*") + named else named
            dialogs.openFile("Open".loc, directory, patterns, filesName)?.let(::open)
        }
    }

    /**
     * Asks, under [title], for a file of one of [patterns] (`*.wav`), described as [description], starting where the
     * document in front is; then gives it to [then], on the interface's thread. Nothing happens if none is chosen.
     */
    fun askOpen(title: String, patterns: List<String>, description: String, then: (FilePath) -> Unit) {
        scope.launch {
            val directory = worksOn?.let { fileOf(it).parent } ?: recent.firstOrNull()?.parent
            dialogs.openFile(title, directory, patterns, description)?.let(then)
        }
    }

    /** Asks, under [title], where to save a file of one of [patterns], [suggested] at first; then gives it to [then]. */
    fun askSave(title: String, suggested: FilePath, patterns: List<String>, description: String, then: (FilePath) -> Unit) {
        scope.launch { dialogs.saveFile(title, suggested, patterns, description)?.let(then) }
    }

    /** Saves [document] where it was saved last, or asks where for one never saved; then does [then]. */
    open fun save(document: EditorDocument, then: () -> Unit = {}) {
        if (document is PreferencesDocument) return then()
        com.isycat.compose.ditto.keepTyped()
        if (document.untitled) return saveAs(document, then)
        scope.launch { if (saveTo(document, fileOf(document))) then() }
    }

    private val autoSaving = IdentitySet<EditorDocument>()

    /**
     * Saves each document of code with unsaved work that has a file, where saving goes by itself ([toolkit.ui.AutoSave]):
     * as the window loses the keyboard, as another document comes forward and once edits have rested. One never saved is
     * left for Save, which asks where; one that is not code ([EditorDocument.savesByItself], docs/ux-standards.md U7)
     * waits for Save, its work kept against a crash meanwhile ([keepUnsaved]).
     */
    open fun autoSave() {
        if (!toolkit.ui.AutoSave.enabled) return
        for (document in works()) {
            if (!document.savesByItself || !document.canAutoSave || !document.dirty || document.untitled || !autoSaving.add(document)) continue
            scope.launch {
                try {
                    saveTo(document, fileOf(document), byItself = true)
                } finally {
                    autoSaving.remove(document)
                }
            }
        }
    }

    /** What the documents' edits add up to, which changes with each, for [autoSave] to see them rest. */
    fun editsMade(): Int = documents.sumOf { (it.undo?.history?.size ?: 0) * 31 + (if (it.dirty) 1 else 0) }

    /** Asks where to save [document], saves it there, then does [then]. */
    open fun saveAs(document: EditorDocument, then: () -> Unit = {}) {
        if (document is PreferencesDocument) return then()
        com.isycat.compose.ditto.keepTyped()
        val own = typeOf(document)?.extensions.orEmpty()
        val types = typeOf(document)?.saveTypes.orEmpty()
        val title = typeOf(document)?.saveTitle?.loc ?: "Save {file}".loc("file" to document.title)
        scope.launch {
            if (types.isNotEmpty()) {
                val (file, type) = dialogs.saveAs(title, fileOf(document), types, savedAs(document, types))?.let { it.file to it.type } ?: return@launch
                if (saveTo(document, if (type.directory || type.names(file)) file else file.sibling("${file.name}.${type.extensions.first()}"), chosen = true)) then()
                return@launch
            }
            val chosen = dialogs.saveFile(title, fileOf(document), own.map { "*.$it" }.ifEmpty { listOf("*") }, typeOf(document)?.name?.loc ?: filesName) ?: return@launch
            if (saveTo(document, ofItsType(chosen, own), chosen = true)) then()
        }
    }

    /** Which of [types] [document] is saved as now: its file's, the first where it was never saved. */
    private fun savedAs(document: EditorDocument, types: List<SaveType>): SaveType {
        val file = document.file?.takeUnless { document.untitled } ?: return types.first()
        return types.firstOrNull { it.names(file) } ?: types.firstOrNull { it.directory } ?: types.first()
    }

    /** The name of [document] as one file, for a copy of it: a project's directory, and what was never saved, get their type's ending. */
    private fun nameAsFile(document: EditorDocument): String {
        val type = typeOf(document)
        val types = type?.saveTypes.orEmpty()
        val file = fileOf(document)
        val saved = document.file != null && !document.untitled
        if (saved && (types.isEmpty() || !savedAs(document, types).directory)) return file.name
        return ofItsType(file, types.firstOrNull { !it.directory }?.extensions ?: type?.extensions.orEmpty()).name
    }

    /** [file] with an extension of its type's [own]: a name without one takes the first; one of them keeps it. */
    private fun ofItsType(file: FilePath, own: List<String>): FilePath =
        if (own.isEmpty() || file.extension.lowercase() in own) file else file.sibling("${file.name}.${own.first()}")

    /**
     * Hands the person a copy of [document] as it stands, unsaved work included, as a download ([HostPlatform.download]),
     * where the platform has them ([HostPlatform.downloads]). What Save would write, named as its file or, never saved, as
     * its title; each further file its [EditorDocument.snapshot] writes is a download too. The document stays as unsaved as
     * it was, and its file as it is. One that writes its own file alone (no snapshot) gives that file, once saved.
     * [problem] says what failed.
     */
    open fun download(document: EditorDocument) {
        if (document is PreferencesDocument || !platform.downloads) return
        scope.launch {
            try {
                val file = fileOf(document)
                val name = nameAsFile(document)
                val save = document.snapshot()
                if (save == null && (document.file == null || document.untitled || document.dirty)) {
                    return@launch warn("Save {file} first: only its saved file can be downloaded".loc("file" to document.title))
                }
                val copies = withContext(opensOn) {
                    if (save == null) listOf(name to documentContext.files.read(file)) else written(save, name)
                }
                for ((called, bytes) in copies) platform.download(called, bytes)
                problem = save?.said
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                problem = "{file} could not be downloaded: {why}".loc("file" to document.title, "why" to (failure.message ?: failure::class.simpleName))
                log.error(problem!!, failure)
            }
        }
    }

    /** The files [save] writes under [name], that one first, kept in memory: none of the program's files changes. */
    private suspend fun written(save: DocumentSnapshot, name: String): List<Pair<String, ByteArray>> {
        val aside = WrittenAside(documentContext.files)
        // In a directory of its own, so it finds no file there, its document's own last one among them.
        val copy = platform.documentsDirectory().resolve(DOWNLOADING).resolve(name)
        save.write(aside, copy)
        val taken = aside.taken()
        val first = taken[copy] ?: throw toolkit.files.FileProblem("nothing was written".loc)
        return listOf(name to first) + (taken - copy).map { (path, bytes) -> path.name to bytes }
    }

    /**
     * Whether [contentOf] has anything of [document] to give: what it writes elsewhere, for Save or against a crash, or
     * its own file where that holds all of it.
     */
    fun hasContent(document: EditorDocument): Boolean = document !is PreferencesDocument &&
        (document.crashCopy() != null || document.file != null && !document.untitled && !document.dirty)

    /**
     * [document]'s content as it stands, unsaved work included, taken now, on the interface's thread, for another use than
     * saving it. What comes back gives its files, by name, the document's own first: called off that thread, it changes no
     * file and tells the document nothing. It throws saying why where it can't.
     */
    fun contentOf(document: EditorDocument): suspend () -> Map<String, ByteArray> {
        val file = fileOf(document)
        val save = document.snapshot()
        val kept = if (save == null) document.crashCopy() else null
        val own = typeOf(document)?.extensions.orEmpty()
        val name = when {
            // In its type's own form, which holds all of it, as the copies kept against a crash.
            kept != null && own.isNotEmpty() && file.extension.lowercase() != own.first() -> "${file.name.removeSuffix(".${file.extension}")}.${own.first()}"
            else -> nameAsFile(document)
        }
        return { withContext(opensOn) { (save ?: kept)?.let { written(it, name).toMap() } ?: mapOf(name to documentContext.files.read(file)) } }
    }

    /** Closes [document], asking first if it has work unsaved. */
    open fun close(document: EditorDocument) {
        if (!closes(document)) return
        if (document is PreferencesDocument) preferencesOpen = false else open.close(document)
    }

    /** The documents finishing what they have under way ([EditorDocument.settle]), each with whether it did. */
    private val settling = HashMap<EditorDocument, Deferred<Boolean>>()

    /** The documents that last did not finish, which the person was told: asked to close again, they no longer hold it up. */
    private val unsettled = HashSet<EditorDocument>()

    /**
     * Has [of] finish what they have under way, then does [then]: at once where none has anything. Where one does not
     * finish, [problem] says so in place of [then], once: the person who closes again means it.
     */
    private fun settle(of: List<EditorDocument>, then: () -> Unit) {
        val runs = of.map { document ->
            document to (settling[document] ?: scope.async(start = CoroutineStart.UNDISPATCHED) { settled(document) }.also { if (!it.isCompleted) settling[document] = it })
        }
        val waiting = runs.map { it.second }
        fun done() {
            for ((document, run) in runs) if (settling[document] === run) settling.remove(document)
            val failed = runs.filter { (document, run) -> document in documents && (run.isCancelled || !run.getCompleted()) }.map { it.first }
            val told = unsettled.containsAll(failed)
            unsettled.removeAll(of.toSet())
            unsettled.addAll(failed)
            if (told) then() else problem = "{file} did not finish what it was doing, so it stays open. Close again to close it anyway; what it was doing may be lost".loc("file" to failed.first().title)
        }
        // Nothing to wait for is done here and now, as the press that asked expects.
        if (waiting.all { it.isCompleted }) done() else scope.launch {
            waiting.joinAll()
            done()
        }
    }

    /** Whether [document] finished what it had under way, in time and without failing. */
    private suspend fun settled(document: EditorDocument): Boolean = try {
        val inTime = withTimeoutOrNull(SETTLE_MILLIS) {
            document.settle()
            true
        }
        if (inTime == null) log.warning("${document.title} did not finish what it was doing in ${SETTLE_MILLIS / 1000} seconds")
        inTime == true
    } catch (failure: Exception) {
        // The program's own end is no failure of the document's.
        currentCoroutineContext().ensureActive()
        log.warning("${document.title} did not finish what it was doing: ${failure.message}")
        false
    }

    /** Quits, asking first, once, about every document with work unsaved, each having finished what it had under way ([EditorDocument.settle]). */
    fun quit() = open.whenSaved(::leave)

    /** The program's updates, which its window asks about; null where it has none. The frame sets them before its window shows. */
    var updates: toolkit.appshell.update.Updates? by mutableStateOf(null)

    /** What the program opens as it starts anew once this run ends; null where it only ends. */
    var startsAnewWith: List<FilePath>? = null
        private set

    /** Quits as [quit] does, to start anew with the directory worked in and the documents open. Where the person goes back from the question about unsaved work, neither. */
    fun quitToStartAnew() = open.whenSaved {
        startsAnewWith = listOfNotNull(workspace) + documents.mapNotNull { it.file }
        leave()
    }

    private fun leave() {
        stopListeningRecovery()
        // What was let go unsaved closes with its kept work, so none of it is offered back as the program next starts.
        open.unsaved.forEach(open::drop)
        documentContext.close()
        docks.keep()
        // Nothing unsaved is left: this run's kept work goes, after any copy still being written (on the same thread
        // as each copy), so none comes back once its directory has gone; then the program ends. Nothing blocks: the
        // frame lets its windows go once it is told.
        scope.launch {
            recovery?.let { recovery -> runCatching { withContext(opensOn) { recovery.close() } } }
            onQuit()
        }
    }

    /** Answers [asking]: saves its documents, then does what was asked. */
    fun saveAsked() = open.saveAsked()

    /** Answers [asking]: drops its documents' unsaved work and does what was asked. */
    fun discardAsked() = open.discardAsked()

    /** Answers [asking]: does nothing, the documents kept open as they are. */
    fun cancelAsked() = open.cancelAsked()

    /** Whether [document] has work closing it would lose: changes not saved, or never saved at all. */
    fun unsaved(document: EditorDocument): Boolean = open.unsaved(document)

    /**
     * Saves [document] to [file]: what it holds now, written off the interface's thread, then marked saved; says in
     * [problem] what failed. Whether it saved. [chosen] is whether the person chose [file] for it now, as Save as asks.
     */
    private suspend fun saveTo(document: EditorDocument, file: FilePath, byItself: Boolean = false, chosen: Boolean = false): Boolean {
        saving += document
        try {
            return write(document, file, byItself, chosen)
        } finally {
            saving.removeAt(saving.indexOfFirst { it === document })
        }
    }

    /** The documents being saved now, one as often as it is ([saveTo]). On the interface's thread. */
    private val saving = ArrayList<EditorDocument>()

    /** What [saveTo] does, [document] counted among those being saved meanwhile. */
    private suspend fun write(document: EditorDocument, file: FilePath, byItself: Boolean, chosen: Boolean): Boolean {
        // One that writes only its own file saves as it saves itself.
        val save = document.snapshot() ?: return saveItself(document, file, byItself, chosen)
        try {
            withContext(opensOn) {
                // Saving by itself comes from no click, in which alone a browser asks.
                if (!byItself) allow(file)
                save.write(documentContext.files, file)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            problem = "{file} could not be saved: {why}".loc("file" to document.title, "why" to (failure.message ?: failure::class.simpleName))
            log.error(problem!!, failure)
            return false
        }
        save.savedAs(file)
        savedWork(document)
        problem = save.said
        filesLately.note(file)
        return true
    }

    /**
     * Saves [document], which writes its own file alone ([EditorDocument.snapshot] null), as its [EditorDocument.saveAndWait]
     * says, or as its [EditorDocument.saveByItself] does where saving went [byItself].
     */
    private suspend fun saveItself(document: EditorDocument, file: FilePath, byItself: Boolean, chosen: Boolean): Boolean {
        // Save has one with no file that is not untitled save where it saves itself, as an environment never saved saves its
        // assets alone; Save as has it save to the file the person chose.
        val elsewhere = document.untitled || document.file != file && (chosen || document.file != null)
        if (elsewhere && byItself) return false
        return when (val outcome = if (elsewhere) document.saveAndWait(file) else if (byItself) document.saveByItself() else document.saveAndWait()) {
            com.isycat.editormodule.extension.SaveOutcome.Saved -> {
                savedWork(document)
                problem = null
                document.file?.let(filesLately::note)
                true
            }
            is com.isycat.editormodule.extension.SaveOutcome.NotSaved -> {
                problem = "{file} could not be saved: {why}".loc("file" to document.title, "why" to outcome.why)
                false
            }
        }
    }

    /** [document] is saved, in every view of it: nothing is kept of it against a crash any more. */
    internal open fun savedWork(document: EditorDocument) = viewsOf(document).forEach { view ->
        recovered.removeAll { it === view }
        forgetKept(view)
    }

    /** The file [document] saves to, or for one that is no file's, where Save as starts: its title in the documents directory. */
    private fun fileOf(document: EditorDocument): FilePath = document.file ?: platform.documentsDirectory().resolve(document.title)

    /** What was opened lately as the preferences keep it under [key], kept there off the interface's thread as it changes. */
    private fun recentFiles(key: String) = RecentFiles(
        preferences?.read(key)?.lines()?.filter { it.isNotBlank() }?.map { FilePath.of(it) }.orEmpty(), RECENT,
    ) { kept -> preferences?.let { preferences -> scope.launch(opensOn) { preferences.write(key, kept.joinToString("\n")) } } }

    companion object {
        /** How many files opened lately it keeps, and how many directories. */
        const val RECENT = 8

        /** What the preferences keep the first side's part of a split main window under ([keepSplit]). */
        private const val SPLIT = "split"

        /** How long a document closing may take to finish what it has under way ([EditorDocument.settle]). */
        private const val SETTLE_MILLIS = 10_000L

        /** How far down the causes of a scope's end a failure is looked for. */
        private const val CAUSES = 20

        /** The directory a copy to download is written as if in ([download]), where nothing is. */
        private const val DOWNLOADING = ".downloading"

        private const val RECENT_KEY = "recent-files"
        private const val RECENT_DIRECTORIES_KEY = "recent-directories"
    }
}

/** A set of objects told apart by identity alone, as documents are, whatever their own equals says. */
internal class IdentitySet<T : Any> {
    private val items = ArrayList<T>()

    operator fun contains(item: T): Boolean = locked(items) { items.any { it === item } }

    /** Adds [item]; whether it was not there. */
    fun add(item: T): Boolean = locked(items) { if (items.any { it === item }) false else items.add(item) }

    fun remove(item: T): Boolean = locked(items) { items.removeAll { it === item } }

    operator fun plusAssign(item: T) {
        add(item)
    }

    operator fun minusAssign(item: T) {
        remove(item)
    }
}

/** The parts of one window the keyboard goes round, as F6 has it, for what draws the window to say ([HostDocuments.windowAreas]). */
interface WindowAreas {
    /** Moves the keyboard to the part [step] along from the one that has it, round from the last to the first, past those with nothing that takes it. Whether it moved. */
    fun turn(step: Int): Boolean

    /**
     * Hides the panels that float over the document, or shows them again, as Tab does while nothing in the window has the
     * keyboard; where the document's view has it, the view hears Tab itself. False with nothing done: Tab goes on.
     */
    fun hidePanels(): Boolean
}

/** How many closed tabs are kept to bring back. */
private const val CLOSED_KEPT = 50
