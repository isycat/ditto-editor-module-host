package com.isycat.editormodule.frame

import androidx.compose.runtime.snapshotFlow
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.SaveOutcome
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.GuestDocuments
import com.isycat.editormodule.host.GuestMenu
import com.isycat.editormodule.host.OuterWindow
import com.isycat.editormodule.host.writtenFiles
import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import toolkit.appshell.PreferencesPage
import toolkit.appshell.keys.KeyChord
import toolkit.files.FilePath

/** What a guest leaves to the window it is in, asked over [wire], its documents by their [numbers]. */
internal class GuestWindow(private val wire: GuestWire, private val scope: CoroutineScope, private val numbers: GuestNumbers) : OuterWindow {
    private fun about(call: Int, document: EditorDocument, more: MessageWriter.() -> Unit = {}) {
        numbers.push()
        wire.call(call, { int(numbers.of(document)); more() })
    }

    override fun show(document: EditorDocument, type: String?) {
        val number = numbers.of(document)
        wire.call(ToWindow.SHOW, { int(number); text(type); numbers.state(document, this) })
        numbers.push()
    }

    override fun closed(document: EditorDocument) {
        val number = numbers.forget(document) ?: return
        wire.call(ToWindow.CLOSED, { int(number) })
    }

    override fun close(document: EditorDocument) = about(ToWindow.CLOSE, document)

    override fun save(document: EditorDocument, elsewhere: Boolean, then: () -> Unit) {
        numbers.push()
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            wire.ask(ToWindow.SAVE, { int(numbers.of(document)); boolean(elsewhere) }) {}
            then()
        }
    }

    override fun saved(document: EditorDocument) = about(ToWindow.SAVED, document)

    override fun download(document: EditorDocument) = about(ToWindow.DOWNLOAD, document)

    override fun replace(document: EditorDocument, with: EditorDocument) = about(ToWindow.REPLACE, document) {
        int(numbers.of(with))
        numbers.state(with, this)
    }

    override fun open(file: FilePath, previewed: Boolean) {
        numbers.push()
        wire.call(ToWindow.OPEN, { string(file.text); boolean(previewed) })
    }

    override fun run(command: Command): Boolean {
        numbers.push()
        return wire.call(ToWindow.RUN, { string(command.id) }) { boolean() }
    }

    override fun showStart() = wire.call(ToWindow.START)

    override fun openPreferences(page: String?) = wire.call(ToWindow.PREFERENCES, { text(page) })

    /**
     * Gives the window [chord]: before what has the keyboard here sees it ([preview]), or as nothing here took it; [typing]
     * says a field here is typed in, whose document's own keys wait. Whether the window did anything with it.
     */
    fun pressed(chord: KeyChord, preview: Boolean, typing: Boolean): Boolean {
        numbers.push()
        return wire.call(ToWindow.PRESSED, { string(chord.toString()); boolean(preview); boolean(typing) }) { boolean() }
    }
}

/** The guest's documents as the window knows them, each by a number, and what it was last told of each. */
internal class GuestNumbers(private val wire: GuestWire, private val scope: CoroutineScope) {
    private class Known(val number: Int, val document: EditorDocument) {
        var told: GuestState? = null
        var following: Job? = null
    }

    val icons = IconsWritten()
    private val known = ArrayList<Known>()
    private var next = 0

    fun of(document: EditorDocument): Int = knownOf(document).number

    private fun knownOf(document: EditorDocument) = known.firstOrNull { it.document === document } ?: Known(next++, document).also(known::add)

    fun document(number: Int): EditorDocument = known.firstOrNull { it.number == number }?.document ?: error("the document has closed")

    fun find(number: Int): EditorDocument? = known.firstOrNull { it.number == number }?.document

    fun forget(document: EditorDocument): Int? = known.firstOrNull { it.document === document }?.let {
        it.following?.cancel()
        known.remove(it)
        it.number
    }

    /** Writes what [document] is now; from here on the window hears as it changes. */
    fun state(document: EditorDocument, to: MessageWriter) {
        val of = knownOf(document)
        val now = GuestState.of(document)
        of.told = now
        now.write(to, icons)
        if (of.following == null) of.following = scope.launch { snapshotFlow { GuestState.of(document) }.collect { tell(of, it) } }
    }

    private fun tell(of: Known, now: GuestState) {
        if (of.told == now) return
        of.told = now
        wire.call(ToWindow.STATE, { int(of.number); now.write(this, icons) })
    }

    /** Tells the window at once of what changed, not as the next frame would: before it acts on a document. */
    fun push() {
        for (of in known.toList()) if (of.told != null) tell(of, GuestState.of(of.document))
    }
}

/**
 * A program at work as a guest: answers what the window it is in asks of it ([ToGuest]), on [state]'s documents, and tells
 * it what changes. [focus] gives its view the keyboard.
 */
internal class GuestProgram(
    private val state: GuestDocuments, private val program: EditorProgram, private val wire: GuestWire, private val numbers: GuestNumbers, private val scope: CoroutineScope, private val focus: () -> Unit,
) {
    private val icons get() = numbers.icons
    private val deeds = GuestDeeds()

    /** Contents taken to be written, by number; a few of each document's, should the window never say it is done with one. */
    private val taken = LinkedHashMap<Int, Pair<EditorDocument, DocumentSnapshot>>()
    private var takes = 0

    init {
        wire.answers = ::answer
        wire.answersLater = ::answerLater
    }

    /** Tells the window of settings changed here, and of how far down its notices stand, from now on. */
    fun start() {
        scope.launch { snapshotFlow { chosenNow(state.settings) }.collect(toldOnce { wire.call(ToWindow.SETTINGS) }) }
        scope.launch { snapshotFlow { program.noticeTop(state).value }.collect { wire.call(ToWindow.NOTICE_TOP, { int(it.toRawBits()) }) } }
    }

    private fun answer(call: Int, from: MessageReader, to: MessageWriter) {
        when (call) {
            ToGuest.NEW -> {
                val type = type(from.string())
                val document = type.new(state.moduleContext)
                to.boolean(document != null)
                if (document != null) taken(document, type, to)
            }
            ToGuest.FRONT -> state.front(from.int().takeIf { it >= 0 }?.let(numbers::find), null)
            ToGuest.PAGE -> state.front(null, from.string().let { id -> pages().flatMap { it.withPages }.firstOrNull { it.id == id } })
            ToGuest.CLOSE -> numbers.find(from.int())?.let { document ->
                val number = numbers.forget(document)
                deeds.forget("keys $number")
                deeds.forget("commands $number")
                taken.values.removeAll { it.first === document }
                state.drop(document)
            }
            ToGuest.DISCARD -> of(from).discard()
            ToGuest.PERFORM -> {
                val document = of(from)
                val id = from.string()
                to.boolean(Command.STANDARD.firstOrNull { it.id == id }?.let(document::perform) == true)
            }
            ToGuest.UNDO -> of(from).undo?.undo()
            ToGuest.REDO -> of(from).undo?.redo()
            ToGuest.JUMP -> of(from).undo?.jumpTo(from.int())
            ToGuest.STEPS -> of(from).undo.let { undo ->
                to.strings(undo?.history.orEmpty().map { it.name })
                to.strings(undo?.future.orEmpty().map { it.name })
            }
            ToGuest.COMMANDS -> from.int().let { number -> deeds.write("commands $number") { deed -> to.menu(numbers.document(number).commands(), icons, deed) } }
            ToGuest.KEYS -> from.int().let { number -> deeds.write("keys $number") { deed -> to.keys(numbers.document(number).keyActions, deed) } }
            ToGuest.DO -> deeds.run(from.int())
            ToGuest.CAN -> to.boolean(deeds.run(from.int()) == true)
            ToGuest.MENU -> {
                val menu = GuestMenu(state, program)
                deeds.write("menu") { deed -> to.menu(menu.items, icons, deed, menu::own) }
            }
            ToGuest.FINDS -> deeds.write("finds") { deed -> to.finds(program.searchables(state), icons, deed) }
            ToGuest.PAGES -> to.pages(pages())
            ToGuest.SNAPSHOT -> {
                val document = of(from)
                val snapshot = if (from.boolean()) document.crashCopy() else document.snapshot()
                to.int(if (snapshot == null) -1 else takes++.also { number ->
                    taken[number] = document to snapshot
                    taken.entries.filter { it.value.first === document }.dropLast(TAKEN_KEPT).forEach { taken.remove(it.key) }
                })
            }
            ToGuest.SAVED_AS -> taken.remove(from.int())?.second?.savedAs(FilePath.of(from.string()))
            ToGuest.FORGET -> taken.remove(from.int())
            ToGuest.FOCUS -> {
                focus()
                state.front?.takeKeyboard()
            }
            ToGuest.DROPPED -> to.boolean(of(from).dropped(from.strings().map { FilePath.of(it) }))
            ToGuest.SETTINGS -> {
                state.settings.interfaceSettings.readAgain()
                state.settings.keymap.readAgain()
            }
            ToGuest.VIEW -> to.boolean(of(from).showView(from.string()))
            else -> error("the program does not know call $call")
        }
        if (call in CHANGES) numbers.push()
    }

    private suspend fun answerLater(call: Int, from: MessageReader, to: MessageWriter) {
        when (call) {
            ToGuest.OPEN -> {
                val type = type(from.string())
                val file = FilePath.of(from.string())
                state.platform.allow(file)
                val document = type.open(state.moduleContext, file)
                to.boolean(document != null)
                if (document != null) taken(document, type, to)
            }
            ToGuest.RECOVER -> {
                val type = type(from.string())
                val document = type.recover(state.moduleContext, FilePath.of(from.string()), from.text()?.let { FilePath.of(it) })
                to.boolean(document != null)
                if (document != null) taken(document, type, to)
            }
            ToGuest.WRITE -> {
                val snapshot = takenOf(from)
                val file = FilePath.of(from.string())
                state.platform.allow(file)
                snapshot.write(state.platform.files, file)
                to.text(snapshot.said)
            }
            ToGuest.BYTES -> {
                val snapshot = takenOf(from)
                to.list(writtenFiles(state.platform.files, snapshot, FilePath.of(from.string())).toList()) { (file, bytes) ->
                    string(file.text)
                    bytes(bytes)
                }
                to.text(snapshot.said)
            }
            ToGuest.SAVE -> {
                val document = of(from)
                val byItself = from.boolean()
                val file = from.text()?.let { FilePath.of(it) }
                if (!byItself) (file ?: document.file)?.let { state.platform.allow(it) }
                val outcome = if (file != null) document.saveAndWait(file) else if (byItself) document.saveByItself() else document.saveAndWait()
                numbers.push()
                to.text((outcome as? SaveOutcome.NotSaved)?.why)
            }
            ToGuest.SETTLE -> {
                of(from).settle()
                numbers.push()
            }
            else -> error("the program does not know call $call")
        }
    }

    private fun of(from: MessageReader): EditorDocument = numbers.document(from.int())

    private fun takenOf(from: MessageReader): DocumentSnapshot = taken[from.int()]?.second ?: error("the document has closed")

    /** [document], made or read for the window, which shows it once it is told its number and state. */
    private fun taken(document: EditorDocument, type: FileDocumentType, to: MessageWriter) {
        state.take(document, type)
        to.int(numbers.of(document))
        numbers.state(document, to)
    }

    private fun type(id: String): FileDocumentType = state.extensions.files.firstOrNull { it.id == id } ?: error("${program.name} has no type of file $id")

    private fun pages(): List<PreferencesPage> = program.pages(state) + state.extensions.preferencesPages

    private fun MessageWriter.pages(pages: List<PreferencesPage>): Unit = list(pages) {
        string(it.id)
        string(it.title)
        string(it.description)
        icons.write(it.icon, this)
        pages(it.pages)
    }

    private companion object {
        /** How many contents of one document are kept to be written. */
        const val TAKEN_KEPT = 6

        /** What may change a document, whose state the window then has before the call is over. */
        val CHANGES = setOf(ToGuest.DISCARD, ToGuest.PERFORM, ToGuest.UNDO, ToGuest.REDO, ToGuest.JUMP, ToGuest.DO, ToGuest.SAVED_AS, ToGuest.DROPPED, ToGuest.VIEW, ToGuest.CLOSE)
    }
}

/** What the person chose that both programs follow, read as state. */
internal fun chosenNow(settings: com.isycat.editormodule.host.HostSettings<Command>): List<Any?> = settings.interfaceSettings.chosen + settings.keymap.changes

/** [tell], but for what is there as it begins. */
internal fun <T> toldOnce(tell: () -> Unit): suspend (T) -> Unit {
    var first = true
    return { if (first) first = false else tell() }
}
