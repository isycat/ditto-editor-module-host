package com.isycat.editormodule.host

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.FileDocumentType
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import toolkit.appshell.DocumentKind
import toolkit.appshell.FileTypesOffer
import toolkit.appshell.OpenDocuments
import toolkit.appshell.keys.Keymap
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.files.filePath
import toolkit.files.path
import toolkit.text.loc

/** Where a program asks which file to open or to save to: the system's own dialogs, or a test's answers. */
interface HostDialogs {
    /** The file to open, starting in [directory] where there is one; null if none was chosen. */
    suspend fun openFile(title: String, directory: Path?, patterns: List<String>, description: String): Path?

    /** The file to save to, [suggested] at first; null if none was chosen. */
    suspend fun saveFile(title: String, suggested: Path, patterns: List<String>, description: String): Path?

    /** The directory to work in, starting in [directory] where there is one; null if none was chosen, as dialogs that ask none choose. */
    suspend fun chooseDirectory(title: String, directory: Path?): Path? = null
}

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
     * Where a file is read and made into a document, or a document written and the files opened lately kept: off the
     * interface's thread, one at a time, so a file that takes long to read or write never holds the window; a test's own,
     * at once.
     */
    internal val opensOn: kotlin.coroutines.CoroutineContext = OPENING,
    /** Where unsaved work is kept against a crash ([keepUnsaved]), or nowhere. */
    private val recovery: HostRecovery? = null,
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
     * as an IDE opens a source file with its build's root.
     */
    private val directoryOf: (Path) -> Path? = { it.parent },
) {
    /**
     * The directory the program works in ([openDirectory]), whose files its documents and panels work with; null while it
     * works on single files.
     */
    var workspace: Path? by mutableStateOf(null)
        private set

    /**
     * What its documents have to work with: its log, preferences, keys and documents, its modules' services, and the
     * [workspace]. One for each directory opened: another directory opened, the last one's is closed with what it shared.
     */
    var documentContext: HostContext by mutableStateOf(HostContext(this, preferences, settings.keymap, null))
        private set
    /** The tabs, their windows and the save prompt's question, as every program has them. */
    val open = OpenDocuments(object : DocumentKind<EditorDocument> {
        override fun title(document: EditorDocument) = document.title
        // A document never saved has nothing to save until something is put in it: as empty as it began, it closes without asking.
        override fun unsaved(document: EditorDocument) = document.dirty
        override fun save(document: EditorDocument, then: () -> Unit) = this@HostDocuments.save(document, then)
        override fun discard(document: EditorDocument) = document.discard()
        override fun closed(document: EditorDocument) {
            recovered -= document
            forgetKept(document)
            synchronized(typed) { typed -= document }
            runCatching { document.close() }.onFailure { log.warning("${document.title} did not close cleanly: ${it.message}") }
        }
    })

    /** Where the modules' panels dock round the documents in the main window ([HostDocks]). */
    val docks = HostDocks(extensions.panels.map(::HostPanel), { front }, preferences)

    /** Where the modules' panels work: the documents, and the one in front. */
    val panelPlace = HostPanelPlace(this)

    /** Every document open, whichever window shows it. */
    val documents: androidx.compose.runtime.snapshots.SnapshotStateList<EditorDocument> get() = open.documents

    /** The files being opened now, each showing as a tab that says so until its document shows or it says why not. */
    val opening = mutableStateListOf<Path>()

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

    /** The document showing in [window], the main one for null. */
    fun frontOf(window: toolkit.ui.TabWindow<EditorDocument>?): EditorDocument? = open.frontOf(window)

    /** The documents [window] shows as tabs, the main one's for null, in their tabs' order. */
    fun documentsIn(window: toolkit.ui.TabWindow<EditorDocument>?): List<EditorDocument> = open.documentsIn(window)

    /** The documents with work unsaved that closing one or quitting asks about, and what follows once it is answered. */
    val asking: OpenDocuments.Asking<EditorDocument>? get() = open.asking

    /** What went wrong last, shown until it is put away or something else is done. */
    var problem: String? by mutableStateOf(null)

    /** The offer to open the program's files when they are double-clicked, which its main window shows in a bar; none where it is never made. */
    var fileTypes: FileTypesOffer? = null

    /** Whether the program's menu, behind the hamburger at the start of its tab bar, is open. */
    var menuOpen by mutableStateOf(false)

    /** Whether Preferences is open (the standard look's hostPreferencesPages). */
    var preferencesOpen by mutableStateOf(false)

    /** Whether the keyboard shortcuts window is open (the standard look's ShortcutsWindow). */
    var shortcutsOpen by mutableStateOf(false)

    /** The entry of the program's menu whose submenu shows as the menu opens, by its label, as a tour opens one; null for none. */
    var submenuOpen by mutableStateOf<String?>(null)

    /** The files opened or saved lately, the latest first, those still there. */
    var recent: List<Path> by mutableStateOf(readRecent(RECENT_KEY))
        private set

    /** Work a run that crashed or was killed left unsaved, offered back until it is opened or let go; read as the program starts. */
    var leftUnsaved: List<HostRecovery.Kept> by mutableStateOf(emptyList())
        private set

    init {
        if (recovery != null) scope.launch {
            leftUnsaved = withContext(opensOn) { runCatching { recovery.left() }.getOrDefault(emptyList()) }
        }
    }

    /**
     * Keeps each open document's unsaved work against a crash: written as its Save would write it, off the interface's
     * thread, into this run's recovery directory, with the file it saves to. Called every so often while the program runs. A
     * document never saved and never edited (a new plant as it started) keeps nothing: it has nothing to lose. Nor does
     * one whose file is very large ([HostRecovery.LARGEST]), which writing again every so often would cost more than it
     * keeps safe (U7): its work waits for Save alone. Each is kept as its type's, which opens it again.
     */
    fun keepUnsaved() {
        val recovery = recovery ?: return
        for (document in documents.toList()) {
            val untitled = document.untitled
            if (!document.dirty && !(untitled && (document.undo?.canUndo == true || document in recovered))) continue
            val file = fileOf(document)
            val save = document.snapshot() ?: continue
            val copy = recovery.copyOf(document, file.extension.ifEmpty { savedAs(document) ?: "copy" })
            val title = document.title
            val type = typeOf(document)?.id
            scope.launch(opensOn) {
                runCatching {
                    if (!untitled && recovery.tooLarge(file)) return@runCatching
                    java.nio.file.Files.createDirectories(copy.parent)
                    save.write(documentContext.files, copy.filePath)
                    recovery.noted(copy, if (untitled) null else file, title, type)
                }.onSuccess { keepFailed = false }.onFailure { failure ->
                    log.warning("Could not keep $title's unsaved work: ${failure.message}")
                    // Said once, until keeping works again, not each time it is tried.
                    if (!keepFailed) {
                        keepFailed = true
                        val why = (failure as? java.nio.file.FileSystemException)?.reason ?: failure.message ?: failure::class.simpleName
                        scope.launch { problem = "Unsaved work can't be kept against a crash ({why}). Save your work to keep it safe.".loc("why" to why) }
                    }
                }
            }
        }
    }

    /** Whether keeping unsaved work failed the last time it was tried, so the problem is said once. */
    @Volatile private var keepFailed = false

    /** Runs [block] on the files' thread, a failure logged, never thrown: what recovery deletes is no reason to stop. */
    private fun tidy(what: String, block: () -> Unit) {
        scope.launch(opensOn) { runCatching(block).onFailure { log.warning("Could not delete $what: ${it.message}") } }
    }

    /** Documents opened from work a crashed run left, kept again until saved, though nothing is undone or redone in them yet. */
    private val recovered: MutableSet<EditorDocument> = java.util.Collections.newSetFromMap(java.util.IdentityHashMap())

    /** Opens the work [leftUnsaved] offers, each as a document never saved, Save asking where, starting where it was. */
    fun openLeftUnsaved() {
        val offered = leftUnsaved
        leftUnsaved = emptyList()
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
                        "{file}'s unsaved work does not open: {why}. It is kept at {place}".loc("file" to left.title, "why" to why, "place" to aside)
                    }
                    log.error(failed.last(), failure)
                    continue
                }
                recovered += document
                show(document)
            }
            if (failed.isNotEmpty()) problem = failed.joinToString("; ")
            recovery?.let { recovery -> tidy("the unsaved work opened again") { recovery.release(kept) } }
        }
    }

    /** Lets the work [leftUnsaved] offers go, its files deleted. */
    fun letLeftUnsavedGo() {
        val kept = leftUnsaved
        leftUnsaved = emptyList()
        recovery?.let { recovery -> tidy("the unsaved work let go") { recovery.release(kept) } }
    }

    /** Deletes [document]'s kept work, as it is saved, closed or dropped. */
    private fun forgetKept(document: EditorDocument) {
        val recovery = recovery ?: return
        val files = recovery.forget(document)
        if (files.isNotEmpty()) tidy("${document.title}'s kept work") { recovery.delete(files) }
    }

    /** The file types it opens, as its modules added them. */
    private val types: List<FileDocumentType> get() = extensions.files

    /** The extensions it opens and saves, and those it brings in. */
    private val opened: List<String> get() = types.flatMap { it.extensions }.distinct()
    private val brought: List<String> get() = types.flatMap { it.imports }.distinct()

    /** What its dialogs call its files: its one type's name, or the program's files. */
    val filesName: String get() = types.singleOrNull()?.name?.loc ?: "{program} files".loc("program" to programName)

    /** The type each open document is of, as it opened as one, written off the interface's thread; one shown new is of the type naming its file's extension. */
    private val typed: MutableMap<EditorDocument, FileDocumentType> = java.util.IdentityHashMap()

    private fun typeOf(document: EditorDocument): FileDocumentType? =
        synchronized(typed) { typed[document] } ?: types.singleOrNull() ?: document.file?.let { file -> extensions.typesNaming(file.path).singleOrNull() }

    /** Shows [document], new, of [type]: what Save as offers it and its crash copies are kept as. */
    fun show(document: EditorDocument, type: FileDocumentType) {
        synchronized(typed) { typed[document] = type }
        show(document)
    }

    /** Shows a new document of [type], where it makes one; whether it did. */
    fun new(type: FileDocumentType): Boolean {
        val document = type.new(documentContext) ?: return false
        show(document, type)
        return true
    }

    /** The extension [document] saves as by default: its type's first. */
    private fun savedAs(document: EditorDocument): String? = typeOf(document)?.extensions?.firstOrNull()

    /**
     * [file] as a document of the first type that names its extension and opens it, else of one taking any file: off the
     * interface's thread. Throws saying why where none does.
     */
    private suspend fun read(file: Path): EditorDocument {
        val candidates = extensions.typesFor(file)
        require(candidates.isNotEmpty()) { "$programName opens ${(opened + brought).joinToString(", ") { ".$it" }} files" }
        for (type in candidates) {
            val document = type.open(documentContext, file.filePath) ?: continue
            synchronized(typed) { typed[document] = type }
            return document
        }
        throw IllegalArgumentException("no kind of file $programName opens takes it")
    }

    /** Work a run that crashed left, as a document of the type it was kept as, else of one naming its file's extension. */
    private suspend fun recover(left: HostRecovery.Kept): EditorDocument {
        val kept = types.filter { it.id == left.type }
        for (type in kept.ifEmpty { extensions.typesFor(left.file ?: left.copy) }) {
            val document = type.recover(documentContext, left.copy.filePath, left.file?.filePath) ?: continue
            synchronized(typed) { typed[document] = type }
            return document
        }
        throw IllegalArgumentException("no kind of file $programName opens keeps work of it")
    }

    /**
     * Shows [document], in a tab of its own once it is new, in the window in use; one open in another window comes
     * forward there, its window asked to come forward too.
     */
    fun show(document: EditorDocument) {
        open.show(document)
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

    /** Closes [window]: its documents go back to the main window, the one it showed showing there. */
    fun closeWindow(window: toolkit.ui.TabWindow<EditorDocument>) = open.closeWindow(window)

    /**
     * Brings forward the tab [step] along from the one in front, round from the last to the first and back, as Ctrl+Tab
     * and Ctrl+Shift+Tab do: from the start, the first tab or the last. False with no tab to bring.
     */
    fun cycle(step: Int): Boolean = open.cycle(step).also { if (it) problem = null }

    /** Shows the program's start, where a new document begins. */
    fun showStart() {
        front = null
    }

    /** What New does: a new document at once where the program makes one so ([newMakesDocument]), else its start. */
    fun newDocument() {
        if (newMakesDocument && extensions.files.any(::new)) return
        showStart()
    }

    /** Shows [file] in the system's file manager, selected in its directory; [problem] says where it could not be. */
    fun reveal(file: Path) {
        toolkit.shell.Outside.reveal(file) { why -> problem = why }
    }

    /**
     * Works in [directory] from now on: once every document is saved or let go, as quitting asks, they close and the
     * documents' context is made anew for it ([documentContext]); kept first among the directories opened lately.
     */
    fun openDirectory(directory: Path) = open.whenSaved {
        val normal = directory.toAbsolutePath().normalize()
        for (document in documents.toList()) open.drop(document)
        val last = documentContext
        workspace = normal
        documentContext = HostContext(this, preferences, settings.keymap, normal)
        last.close()
        directoryFiles = emptyList()
        lookForFiles()
        problem = null
        recentDirectories = (listOf(normal) + recentDirectories.filter { it != normal }).take(RECENT)
        val kept = recentDirectories.joinToString("\n")
        preferences?.let { preferences -> scope.launch(opensOn) { preferences.write(RECENT_DIRECTORIES_KEY, kept) } }
    }

    /**
     * The [workspace]'s files, as quick search finds them, in path order, but those the person's file view hides (dotfiles,
     * what git ignores: [toolkit.ui.FileVisibility]): read off the interface's thread as the directory opens and each time
     * quick search opens ([lookForFiles]), so it never waits on the disk.
     */
    var directoryFiles: List<Path> by mutableStateOf(emptyList())
        private set

    private var looking: kotlinx.coroutines.Job? = null

    /** Reads the [workspace]'s [directoryFiles] again, off the interface's thread; a read of the directory worked in before stops. */
    fun lookForFiles() {
        val directory = workspace ?: return
        looking?.cancel()
        // Made here, on the interface's thread, where it is made first: its state made on the reading thread would be
        // newer than the frame being composed, which then fails to read it and stops drawing the window.
        val visibility = toolkit.ui.FileVisibility.shared
        looking = scope.launch {
            val files = withContext(kotlinx.coroutines.Dispatchers.IO) {
                filesOf(directory, visibility.filter(toolkit.files.GitIgnore.of(directory))) { isActive }
            }
            if (workspace == directory) directoryFiles = files
        }
    }

    private fun filesOf(directory: Path, shown: toolkit.ui.FileVisibility.Filter, going: () -> Boolean): List<Path> {
        val out = ArrayList<Path>()
        java.nio.file.Files.walkFileTree(directory, object : java.nio.file.SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: java.nio.file.attribute.BasicFileAttributes) =
                if (!going()) java.nio.file.FileVisitResult.TERMINATE
                else if (dir == directory || shown.shows(dir, true)) java.nio.file.FileVisitResult.CONTINUE else java.nio.file.FileVisitResult.SKIP_SUBTREE

            override fun visitFile(file: Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                if (attrs.isRegularFile && shown.shows(file, false)) out.add(file)
                return java.nio.file.FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: java.io.IOException) = java.nio.file.FileVisitResult.CONTINUE
        })
        out.sortBy { directory.relativize(it).joinToString("/") }
        return out
    }

    /** Asks which directory to work in, starting at the one worked in, then works in it ([openDirectory]). */
    fun chooseDirectory() {
        scope.launch {
            dialogs.chooseDirectory("Open a directory".loc, workspace ?: recentDirectories.firstOrNull())?.let(::openDirectory)
        }
    }

    /** The directories worked in lately ([openDirectory]), the latest first, those still there. */
    var recentDirectories: List<Path> by mutableStateOf(readRecent(RECENT_DIRECTORIES_KEY))
        private set

    /**
     * Opens [file], or brings it forward if it is open already; a file that does not read says why in [problem]. A file
     * newly opened takes the preview tab's place where it shows a preview ([previews]), as a tab of its own.
     */
    fun open(file: Path) {
        if (worksWhereOpened && workspace == null && documents.isEmpty() && opening.isEmpty()) {
            val directory = directoryOf(file.toAbsolutePath().normalize())
            if (directory != null) {
                openDirectory(directory)
                if (workspace == directory) return open(file)
            }
        }
        val opens = openOf(file.toAbsolutePath().normalize()) == null
        open(file) { opened ->
            val replaced = previewing?.takeIf { opens && it in documents && !edited(it) }
            if (replaced != null && replaced !== opened && replaced in documents) {
                replace(replaced, opened)
                previewing = null
            }
        }
    }

    /** Opens [file] as [open] does, then gives [then] its document, once it shows. */
    private fun open(file: Path, then: (EditorDocument) -> Unit) {
        val normal = file.toAbsolutePath().normalize()
        openOf(normal)?.let { open ->
            show(open)
            then(open)
            return noteRecent(normal)
        }
        if (normal in opening) return
        opening.add(normal)
        scope.launch {
            val opened = try {
                withContext(opensOn) { read(normal) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                problem = "{file} does not open: {why}".loc("file" to normal.name, "why" to (failure.message ?: failure::class.simpleName))
                log.error(problem!!, failure)
                null
            } finally {
                opening.remove(normal)
            }
            if (opened != null) {
                show(opened)
                noteRecent(normal)
                then(opened)
            }
        }
    }

    /** The document open of [file], a normalized path, where one is. */
    private fun openOf(file: Path): EditorDocument? = documents.firstOrNull { !it.untitled && fileOf(it).toAbsolutePath().normalize() == file }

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
    fun preview(file: Path) {
        val normal = file.toAbsolutePath().normalize()
        openOf(normal)?.let { return show(it) }
        open(normal) { opened ->
            // The preview as it stands once this file shows: a file clicked before it, opened since, is the one it takes over.
            val replaced = previewing?.takeIf { it in documents && !edited(it) }
            previewing = opened
            if (replaced != null && replaced !== opened && replaced in documents) open.drop(replaced)
        }
    }

    /** Makes [file]'s preview tab one of its own, as a double click on the file does. */
    fun keep(file: Path) {
        if (previewing?.file == file.filePath) previewing = null
    }

    /** Puts [with] where [document] is among the tabs, showing, and closes [document], its unsaved changes dropped. */
    fun replace(document: EditorDocument, with: EditorDocument) {
        val at = documents.indexOf(document)
        if (previewing === document) previewing = with
        open.drop(document)
        show(with)
        if (at >= 0 && documents.remove(with)) documents.add(at.coerceAtMost(documents.size), with)
    }

    /**
     * Opens each of [files] dropped on the window that the program opens or brings in, as Open does; says in [problem] why
     * none would, where none does. How many it opens.
     */
    fun openDropped(files: List<Path>): Int {
        val taken = files.filter { extensions.typesFor(it).isNotEmpty() }
        if (taken.isEmpty()) {
            problem = "{program} opens {types} files: {dropped} is none of them".loc(files.size, "{program} opens {types} files: {dropped} are none of them", "program" to programName, "types" to (opened + brought).joinToString(", ") { ".$it" }, "dropped" to files.joinToString { it.name })
            return 0
        }
        taken.forEach(::open)
        return taken.size
    }

    /** Asks which of the program's files to open, then opens it. */
    fun chooseFile() {
        scope.launch {
            val directory = front?.let { fileOf(it).parent } ?: recent.firstOrNull()?.parent
            val patterns = (opened + brought).map { "*.$it" }.ifEmpty { listOf("*") }
            dialogs.openFile("Open".loc, directory, patterns, filesName)?.let(::open)
        }
    }

    /**
     * Asks, under [title], for a file of one of [patterns] (`*.wav`), described as [description], starting where the
     * document in front is; then gives it to [then], on the interface's thread. Nothing happens if none is chosen.
     */
    fun askOpen(title: String, patterns: List<String>, description: String, then: (Path) -> Unit) {
        scope.launch {
            val directory = front?.let { fileOf(it).parent } ?: recent.firstOrNull()?.parent
            dialogs.openFile(title, directory, patterns, description)?.let(then)
        }
    }

    /** Asks, under [title], where to save a file of one of [patterns], [suggested] at first; then gives it to [then]. */
    fun askSave(title: String, suggested: Path, patterns: List<String>, description: String, then: (Path) -> Unit) {
        scope.launch { dialogs.saveFile(title, suggested, patterns, description)?.let(then) }
    }

    /** Saves [document] where it was saved last, or asks where for one never saved; then does [then]. */
    fun save(document: EditorDocument, then: () -> Unit = {}) {
        if (document.untitled) return saveAs(document, then)
        scope.launch { if (saveTo(document, fileOf(document))) then() }
    }

    private val autoSaving = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<EditorDocument, Boolean>())

    /**
     * Saves each document of code with unsaved work that has a file, where saving goes by itself ([toolkit.ui.AutoSave]):
     * as the window loses the keyboard, as another document comes forward and once edits have rested. One never saved is
     * left for Save, which asks where; one that is not code ([EditorDocument.savesByItself], docs/ux-standards.md U7)
     * waits for Save, its work kept against a crash meanwhile ([keepUnsaved]).
     */
    fun autoSave() {
        if (!toolkit.ui.AutoSave.enabled) return
        for (document in documents.toList()) {
            if (!document.savesByItself || !document.dirty || document.untitled || !autoSaving.add(document)) continue
            scope.launch {
                try {
                    saveTo(document, fileOf(document))
                } finally {
                    autoSaving.remove(document)
                }
            }
        }
    }

    /** What the documents' edits add up to, which changes with each, for [autoSave] to see them rest. */
    fun editsMade(): Int = documents.sumOf { (it.undo?.history?.size ?: 0) * 31 + (if (it.dirty) 1 else 0) }

    /** Asks where to save [document], saves it there, then does [then]. */
    fun saveAs(document: EditorDocument, then: () -> Unit = {}) {
        val own = typeOf(document)?.extensions.orEmpty()
        scope.launch {
            val chosen = dialogs.saveFile("Save {file}".loc("file" to document.title), fileOf(document), own.map { "*.$it" }.ifEmpty { listOf("*") }, typeOf(document)?.name?.loc ?: filesName) ?: return@launch
            // A name typed without an extension takes its type's own; one of its type's own keeps it.
            val file = if (own.isEmpty() || chosen.extension.lowercase() in own) chosen else chosen.resolveSibling("${chosen.name}.${own.first()}")
            if (saveTo(document, file)) then()
        }
    }

    /** Closes [document], asking first if it has work unsaved. */
    fun close(document: EditorDocument) = open.close(document)

    /** Quits, asking first, once, about every document with work unsaved. */
    fun quit() = open.whenSaved {
        // What was let go unsaved closes with its kept work, so none of it is offered back as the program next starts.
        open.unsaved.forEach(open::drop)
        // Nothing unsaved is left: this run's kept work goes before the program ends.
        // After any copy still being written, so none comes back once its directory has gone.
        recovery?.let { recovery -> runCatching { kotlinx.coroutines.runBlocking(opensOn) { recovery.close() } } }
        documentContext.close()
        docks.keep()
        onQuit()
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
     * [problem] what failed. Whether it saved.
     */
    private suspend fun saveTo(document: EditorDocument, file: Path): Boolean {
        // One that writes only its own file saves as it saves itself.
        val save = document.snapshot() ?: return saveItself(document, file)
        try {
            withContext(opensOn) { save.write(documentContext.files, file.filePath) }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            problem = "{file} could not be saved: {why}".loc("file" to document.title, "why" to (failure.message ?: failure::class.simpleName))
            log.error(problem!!, failure)
            return false
        }
        save.savedAs(file.filePath)
        recovered -= document
        forgetKept(document)
        problem = save.said
        noteRecent(file)
        return true
    }

    /** Saves [document], which writes its own file alone ([EditorDocument.snapshot] null), as its [EditorDocument.saveAndWait] says. */
    private suspend fun saveItself(document: EditorDocument, file: Path): Boolean {
        if (document.untitled || document.file != file) {
            problem = "{file} saves to its own file alone".loc("file" to document.title)
            return false
        }
        return when (val outcome = document.saveAndWait()) {
            com.isycat.editormodule.extension.SaveOutcome.Saved -> {
                forgetKept(document)
                problem = null
                noteRecent(file)
                true
            }
            is com.isycat.editormodule.extension.SaveOutcome.NotSaved -> {
                problem = "{file} could not be saved: {why}".loc("file" to document.title, "why" to outcome.why)
                false
            }
        }
    }

    /** The file [document] saves to, or for one that is no file's, where Save as starts: its title in the documents directory. */
    private fun fileOf(document: EditorDocument): Path = document.file?.path ?: com.isycat.editormodule.documentsDirectory().resolve(document.title)

    /** Puts [file] first among those opened lately, kept in the preferences off the interface's thread. */
    private fun noteRecent(file: Path) {
        val normal = file.toAbsolutePath().normalize()
        recent = (listOf(normal) + recent.filter { it != normal }).take(RECENT)
        val kept = recent.joinToString("\n")
        preferences?.let { preferences -> scope.launch(opensOn) { preferences.write(RECENT_KEY, kept) } }
    }

    private fun readRecent(key: String): List<Path> =
        preferences?.read(key)?.lines()?.filter { it.isNotBlank() }?.mapNotNull { runCatching { Path(it) }.getOrNull() }?.filter { it.exists() }?.take(RECENT).orEmpty()

    companion object {
        /** How many files opened lately it keeps. */
        const val RECENT = 8

        private const val RECENT_KEY = "recent-files"
        private const val RECENT_DIRECTORIES_KEY = "recent-directories"

        /** Where files open: a thread of the reading pool's, one file at a time. */
        val OPENING: kotlin.coroutines.CoroutineContext = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1)
    }
}
