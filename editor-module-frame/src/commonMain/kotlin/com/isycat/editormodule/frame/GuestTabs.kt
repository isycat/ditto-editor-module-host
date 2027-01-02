package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.SaveOutcome
import com.isycat.editormodule.extension.SaveType
import com.isycat.editormodule.host.GuestMenu
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostMenu
import com.isycat.editormodule.host.perform
import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import toolkit.appshell.PreferencesPage
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.text.SourceText
import toolkit.text.loc
import toolkit.ui.MenuItem
import toolkit.ui.SearchResult
import toolkit.ui.model.DocumentHistory
import toolkit.ui.model.HistoryStep

/** What a guest's view shows: a document of its own by its number, or a page of its settings by its id. */
internal sealed interface GuestShown {
    data class Document(val number: Int) : GuestShown
    data class Page(val id: String) : GuestShown
}

/**
 * A window's guest: another program, loaded once, as [load] brings it, when something of its first needs it, whose documents
 * are tabs of the window. Before that it has its file types alone, which say all a window needs to open a file by. One that
 * did not load is loaded again the next time. Everything asked for meanwhile waits for the one load. [scope] is the page's.
 */
internal class GuestProgramTabs(
    private val scope: CoroutineScope,
    /** The documents of the window it is in; null while there is none. */
    private val documents: () -> HostDocuments?,
    /** Shows, in the window, the one view the guest has. */
    private val view: @Composable (GuestProgramTabs, GuestShown?, Modifier) -> Unit,
    private val load: suspend (GuestProgramTabs) -> GuestWire,
) {
    /** What takes a key pressed in the guest's view: the window, as it shows. */
    var keys: EmbeddedKeyHandler = EmbeddedKeyHandler { _, _ -> false }

    /** Whether the key now handed to the window was typed in a field of the guest's. */
    private var typing = false

    /** The loaded program; null until then. */
    var wire: GuestWire? by mutableStateOf(null)
        private set
    private var loading: Deferred<GuestWire>? = null

    val window: HostDocuments? get() = documents()

    private val icons = IconsRead()
    private val tabs = HashMap<Int, GuestTab>()
    private val types = ArrayList<GuestType>()

    /** Where the guest has the window's notices stand, for its document in front. */
    var noticeTop: Dp by mutableStateOf(toolkit.ui.NOTICE_TOP)
        private set

    suspend fun loaded(): GuestWire {
        wire?.let { return it }
        // In the page's own scope: one file closed while it loads ends the load of none of the others.
        val now = loading ?: scope.async { load(this@GuestProgramTabs) }.also { loading = it }
        try {
            val loaded = now.await()
            if (wire == null) {
                wire = loaded
                scope.launch { window?.let { followsSettings(loaded, it) } }
            }
            return loaded
        } catch (failure: Throwable) {
            if (now.isCompleted && loading === now) loading = null
            throw failure
        }
    }

    private suspend fun followsSettings(wire: GuestWire, window: HostDocuments) {
        // What was chosen while it loaded, it read or not.
        wire.call(ToGuest.SETTINGS)
        androidx.compose.runtime.snapshotFlow { chosenNow(window.settings) }.collect(toldOnce { wire.call(ToGuest.SETTINGS) })
    }

    private fun window(): HostDocuments = window ?: error("no window shows the program")

    /** Answers what the guest asks ([ToWindow]), over [wire], which [load] makes. */
    fun serve(wire: GuestWire) {
        wire.answers = ::answer
        wire.answersLater = ::answerLater
    }

    private fun answer(call: Int, from: MessageReader, to: MessageWriter) {
        when (call) {
            ToWindow.STATE -> {
                val number = from.int()
                val now = GuestState.read(from, icons)
                tabs[number]?.state = now
            }
            ToWindow.SHOW -> {
                val number = from.int()
                val type = from.text()
                val state = GuestState.read(from, icons)
                val tab = tabs.getOrPut(number) { GuestTab(this).also { it.number = number } }
                tab.state = state
                types.firstOrNull { it.id == type }?.takeIf { tab !in window().documents }?.let { window().show(tab, it) } ?: window().show(tab)
            }
            ToWindow.CLOSED -> tabs.remove(from.int())?.let { tab ->
                tab.number = null
                window().open.drop(tab)
            }
            ToWindow.CLOSE -> tab(from)?.let(window()::close)
            ToWindow.SAVED -> tab(from)?.let { window().documentContext.saved(it) }
            ToWindow.DOWNLOAD -> tab(from)?.let(window()::download)
            ToWindow.REPLACE -> {
                val replaced = tab(from)
                val number = from.int()
                val state = GuestState.read(from, icons)
                val with = tabs.getOrPut(number) { GuestTab(this).also { it.number = number } }
                with.state = state
                if (replaced != null) window().replace(replaced, with) else window().show(with)
            }
            ToWindow.OPEN -> FilePath.of(from.string()).let { file -> if (from.boolean()) window().preview(file) else window().open(file) }
            ToWindow.RUN -> {
                val id = from.string()
                val command = window().settings.keymap.commands.firstOrNull { it.id == id } ?: Command.STANDARD.firstOrNull { it.id == id }
                to.boolean(command != null && perform(window(), command) { window().searchAsked = true })
            }
            ToWindow.START -> window().showStart()
            ToWindow.PREFERENCES -> window().openPreferences(from.text())
            ToWindow.PRESSED -> {
                val chord = KeyChord.parse(from.string())
                val preview = from.boolean()
                typing = from.boolean()
                try {
                    to.boolean(chord != null && keys.pressed(chord, preview))
                } finally {
                    typing = false
                }
            }
            ToWindow.SETTINGS -> {
                window().settings.interfaceSettings.readAgain()
                window().settings.keymap.readAgain()
            }
            ToWindow.NOTICE_TOP -> noticeTop = Dp(Float.fromBits(from.int()))
            else -> error("the window does not know call $call")
        }
    }

    private suspend fun answerLater(call: Int, from: MessageReader, to: MessageWriter) {
        if (call != ToWindow.SAVE) error("the window does not know call $call")
        val tab = tab(from) ?: error("the document has closed")
        // Never answered where it was not saved: nothing follows then.
        val saved = CompletableDeferred<Unit>()
        if (from.boolean()) window().saveAs(tab) { saved.complete(Unit) } else window().save(tab) { saved.complete(Unit) }
        saved.await()
    }

    private fun tab(from: MessageReader): GuestTab? = tabs[from.int()]

    /** The tab of a document the guest has just made or read, as [from] has it, in [into] where its tab shows already. */
    private fun tabOf(from: MessageReader, into: GuestTab? = null): GuestTab {
        val number = from.int()
        val tab = into ?: GuestTab(this)
        tab.number = number
        tab.state = GuestState.read(from, icons)
        tabs[number] = tab
        return tab
    }

    /** The guest's file type [type], known before it is loaded ([PageGuest.fileType]). */
    fun type(type: GuestType): GuestType = type.also(types::add)

    fun new(type: GuestType, context: DocumentContext): EditorDocument? {
        fun made(wire: GuestWire, into: GuestTab?) = wire.call(ToGuest.NEW, { string(type.id) }) { if (boolean()) tabOf(this, into) else null }
        wire?.let { return made(it, null) }
        // Its tab shows at once, and what is in it once the program has loaded.
        val tab = GuestTab(this)
        tab.state = GuestState("Untitled".loc, null, untitled = true)
        scope.launch {
            val failed = try {
                val wire = loaded()
                when {
                    tab.closed -> null
                    made(wire, tab) != null -> null
                    else -> "It makes no new file".loc
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                failure.message ?: "It did not load".loc
            }
            if (failed != null) {
                context.close(tab)
                window().problem = "{file} does not open: {why}".loc("file" to tab.title, "why" to failed)
                context.log.error(window().problem!!)
            }
        }
        return tab
    }

    suspend fun open(type: GuestType, file: FilePath): EditorDocument? =
        loaded().ask(ToGuest.OPEN, { string(type.id); string(file.text) }) { if (boolean()) tabOf(this) else null }

    suspend fun recover(type: GuestType, copy: FilePath, file: FilePath?): EditorDocument? =
        loaded().ask(ToGuest.RECOVER, { string(type.id); string(copy.text); text(file?.text) }) { if (boolean()) tabOf(this) else null }

    /** The guest's menu, the window's own rows in it those of [rows]; none until it is loaded. */
    fun menu(rows: HostMenu): List<MenuItem> = wire?.let { wire -> wire.call(ToGuest.MENU, read = { menu(icons, { does(wire, it) }, { GuestMenu.row(it, rows) }) }) }.orEmpty()

    fun finds(): List<SearchResult> = wire?.let { wire -> wire.call(ToGuest.FINDS, read = { finds(icons) { does(wire, it) } }) }.orEmpty()

    fun pages(): List<PreferencesPage> = wire?.let { wire -> wire.call(ToGuest.PAGES, read = { pages() }) }.orEmpty()

    private fun MessageReader.pages(): List<PreferencesPage> = list {
        val id = string()
        val title = string()
        val description = string()
        val icon = icons.read(this)
        val under = pages()
        PreferencesPage(title, icon ?: toolkit.ui.Icons.Settings, description, id, under) { modifier -> view(this@GuestProgramTabs, GuestShown.Page(id), modifier) }
    }

    fun does(wire: GuestWire, deed: Int) = wire.call(ToGuest.DO, { int(deed) })

    fun commands(number: Int): List<MenuItem> = wire?.let { wire -> wire.call(ToGuest.COMMANDS, { int(number) }) { menu(icons, { does(wire, it) }) } }.orEmpty()

    fun keys(number: Int): List<KeyAction> = wire?.let { wire ->
        wire.call(ToGuest.KEYS, { int(number) }) {
            keys(window().keyScopesOn(), { !typing && wire.call(ToGuest.CAN, { int(it) }) { boolean() } }, { does(wire, it) })
        }
    }.orEmpty()

    /** Tells the guest what its view shows now: nothing, for null. */
    fun front(shown: GuestShown?) {
        val wire = wire ?: return
        when (shown) {
            is GuestShown.Page -> wire.call(ToGuest.PAGE, { string(shown.id) })
            is GuestShown.Document -> wire.call(ToGuest.FRONT, { int(shown.number) })
            null -> wire.call(ToGuest.FRONT, { int(-1) })
        }
    }

    fun focus() {
        wire?.call(ToGuest.FOCUS)
    }

    /** The tab of the document numbered [number]; null for none. */
    fun tabOf(number: Int): EditorDocument? = tabs[number]

    fun gone(number: Int) {
        tabs.remove(number)
        wire?.call(ToGuest.CLOSE, { int(number) })
    }

    @Composable
    fun View(shown: GuestShown?, modifier: Modifier) = view(this, shown, modifier)

    fun isTheWindows(files: FileStore): Boolean = files === window().platform.files
}

/** A guest's type of file, all a window asks of it known before the guest is loaded. */
internal class GuestType(
    private val guest: GuestProgramTabs, override val id: String, override val name: SourceText, override val icon: ImageVector, override val extensions: List<String>,
    override val imports: List<String>, override val saveTypes: List<SaveType>, override val saveTitle: SourceText?,
) : FileDocumentType {
    override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument? = guest.open(this, file)

    override fun new(context: DocumentContext): EditorDocument? = guest.new(this, context)

    override suspend fun recover(context: DocumentContext, copy: FilePath, file: FilePath?): EditorDocument? = guest.recover(this, copy, file)
}

/** A document of a guest's, as its window has it: a tab like any other, what it holds and shows with the guest. */
internal class GuestTab(private val guest: GuestProgramTabs) : EditorDocument {
    /** Its number with the guest; null before the guest has it, and once it closed there. */
    var number: Int? by mutableStateOf(null)
    var state: GuestState by mutableStateOf(GuestState("", null))
    var closed = false
        private set

    override val title: String get() = state.title
    override val file: FilePath? get() = state.file?.let { FilePath.of(it) }
    override val untitled: Boolean get() = state.untitled
    override val dirty: Boolean get() = state.dirty
    override val tip: String? get() = state.tip
    override val icon: ImageVector? get() = state.icon
    override val savesByItself: Boolean get() = state.savesByItself
    override val canAutoSave: Boolean get() = state.canAutoSave
    override val holdsKeys: Boolean get() = state.holdsKeys
    override val dropPatterns: List<String> get() = state.dropPatterns
    override val views: List<String> get() = state.views

    /** One layout of what is round them, whichever of them shows. */
    override val editor: String get() = "guest"

    fun isOf(program: GuestProgramTabs): Boolean = guest === program

    private fun <T> calls(otherwise: T, call: Int, write: MessageWriter.() -> Unit = {}, read: MessageReader.() -> T): T {
        val number = number ?: return otherwise
        return guest.wire?.call(call, { int(number); write() }, read) ?: otherwise
    }

    private fun calls(call: Int, write: MessageWriter.() -> Unit = {}) = calls(Unit, call, write) {}

    override val undo: DocumentHistory? get() = state.undo?.let(::History)

    private inner class History(private val now: GuestUndo) : DocumentHistory {
        private val names: Pair<List<String>, List<String>> by lazy(LazyThreadSafetyMode.NONE) { calls(emptyList<String>() to emptyList(), ToGuest.STEPS) { strings() to strings() } }

        private inner class Steps(override val size: Int, private val of: () -> List<String>) : AbstractList<HistoryStep>() {
            override fun get(index: Int): HistoryStep = object : HistoryStep {
                override val name: String get() = of().getOrNull(index).orEmpty()
            }
        }

        private fun step(name: String?) = name?.let {
            object : HistoryStep {
                override val name = it
            }
        }

        override val canUndo get() = now.canUndo
        override val canRedo get() = now.canRedo
        override val history: List<HistoryStep> get() = Steps(now.done) { names.first }
        override val future: List<HistoryStep> get() = Steps(now.undone) { names.second }
        override val nextUndo get() = step(now.nextUndo)
        override val nextRedo get() = step(now.nextRedo)
        override val savedAt get() = now.savedAt
        override val undoLabel get() = now.undoLabel
        override val redoLabel get() = now.redoLabel
        override fun undo(): HistoryStep? = nextUndo.also { calls(ToGuest.UNDO) }
        override fun redo(): HistoryStep? = nextRedo.also { calls(ToGuest.REDO) }
        override fun jumpTo(depth: Int) = calls(ToGuest.JUMP) { int(depth) }
    }

    override fun perform(command: Command): Boolean = calls(false, ToGuest.PERFORM, { string(command.id) }) { boolean() }
    override val keyActions: List<KeyAction> get() = number?.let(guest::keys).orEmpty()
    override fun commands(): List<MenuItem> = number?.let(guest::commands).orEmpty()
    override fun showView(name: String): Boolean = calls(false, ToGuest.VIEW, { string(name) }) { boolean() }
    override fun dropped(files: List<FilePath>): Boolean = calls(false, ToGuest.DROPPED, { strings(files.map { it.text }) }) { boolean() }
    override fun takeKeyboard() = guest.focus()
    override fun discard() = calls(ToGuest.DISCARD)

    private suspend fun <T> asks(call: Int, write: MessageWriter.() -> Unit = {}, read: MessageReader.() -> T): T {
        val number = number ?: error("it is still loading")
        return guest.loaded().ask(call, { int(number); write() }, read)
    }

    override suspend fun settle() {
        if (number != null) asks(ToGuest.SETTLE) {}
    }

    private suspend fun saves(byItself: Boolean, file: FilePath?): SaveOutcome = try {
        asks(ToGuest.SAVE, { boolean(byItself); text(file?.text) }) { text()?.let(SaveOutcome::NotSaved) ?: SaveOutcome.Saved }
    } catch (failure: GuestFailure) {
        SaveOutcome.NotSaved(failure.message.orEmpty())
    }

    override suspend fun saveAndWait(): SaveOutcome = saves(byItself = false, null)
    override suspend fun saveAndWait(file: FilePath): SaveOutcome = saves(byItself = false, file)
    override suspend fun saveByItself(): SaveOutcome = saves(byItself = true, null)

    override fun snapshot(): DocumentSnapshot? = take(crash = false)
    override fun crashCopy(): DocumentSnapshot? = take(crash = true)

    private fun take(crash: Boolean): DocumentSnapshot? = calls(-1, ToGuest.SNAPSHOT, { boolean(crash) }) { int() }.takeIf { it >= 0 }?.let(::Taken)

    /** What the guest took of it, kept there: it writes it itself where the window's files are its own too. */
    private inner class Taken(private val number: Int) : DocumentSnapshot {
        override var said: String? = null
            private set

        override suspend fun write(files: FileStore, file: FilePath) {
            val wire = guest.loaded()
            if (guest.isTheWindows(files)) {
                said = wire.ask(ToGuest.WRITE, { int(number); string(file.text) }) { text() }
                return
            }
            val written = wire.ask(ToGuest.BYTES, { int(number); string(file.text) }) { list { FilePath.of(string()) to bytes() }.also { said = text() } }
            for ((path, bytes) in written) files.write(path, bytes)
            wire.call(ToGuest.FORGET, { int(number) })
        }

        override fun savedAs(file: FilePath) = guest.wire?.call(ToGuest.SAVED_AS, { int(number); string(file.text) }) ?: Unit
    }

    override fun close() {
        closed = true
        val had = number ?: return
        number = null
        guest.gone(had)
    }

    @Composable
    override fun Content(modifier: Modifier) = guest.View(number?.let(GuestShown::Document), modifier)
}
