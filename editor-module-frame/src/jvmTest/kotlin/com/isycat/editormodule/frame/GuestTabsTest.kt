package com.isycat.editormodule.frame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.TextSnapshot
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.EditorSession
import com.isycat.editormodule.host.GuestDocuments
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostMenu
import com.isycat.editormodule.host.SessionHome
import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import toolkit.appshell.PreferencesPage
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext
import toolkit.files.FilePath
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import toolkit.ui.SearchKind
import toolkit.ui.SearchResult
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A program's documents as tabs of another's window: the two joined by the bytes that cross between them alone, as two
 * programs in one page are. What the page itself does is checked there (`.github/scripts/page-guest.mjs`).
 */
class GuestTabsTest {
    @get:Rule
    val directory = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())

    /** Where the window's Save as saves. */
    private var saveTo: FilePath? = null
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = saveTo
    }

    private val cardKeys = KeyContext("card", "Card")

    private inner class Card(val context: DocumentContext, file: FilePath, text: String, untitled: Boolean) : EditorDocument {
        override var file by mutableStateOf(file)
        override var untitled by mutableStateOf(untitled)
        var text by mutableStateOf(text)
        var saved by mutableStateOf(text)
        override val title get() = file.name
        override val dirty get() = text != saved
        override val undo = UndoStack()
        override val keyActions = listOf(KeyAction("bump", "Bump", "Adds one", cardKeys, listOf(KeyChord(KeyCodes.B, control = true))) { put("${this.text}+") })
        override fun commands() = listOf(MenuItem("Copy the card") { context.show(Card(context, this.file, text, untitled = true)) })

        fun put(now: String) {
            val before = text
            undo.perform(object : Edit {
                override val name = "Write $now"
                override fun apply() {
                    text = now
                }

                override fun revert() {
                    text = before
                }
            })
        }

        override fun snapshot(): DocumentSnapshot {
            val taken = text
            return TextSnapshot(taken) { to ->
                file = to
                untitled = false
                saved = taken
            }
        }

        @androidx.compose.runtime.Composable
        override fun Content(modifier: androidx.compose.ui.Modifier) = Unit
    }

    private val cardType = object : FileDocumentType {
        override val id = "test.card"
        override val name = "cards"
        override val icon = Icons.File
        override val extensions = listOf("card")
        override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument {
            val text = context.files.read(file).decodeToString()
            require(text != "torn") { "it is torn" }
            return Card(context, file, text, untitled = false)
        }

        override suspend fun recover(context: DocumentContext, copy: FilePath, file: FilePath?): EditorDocument =
            Card(context, file ?: FilePath.of("/Untitled.card"), "", untitled = file == null).also { it.put(context.files.read(copy).decodeToString()) }

        override fun new(context: DocumentContext): EditorDocument = Card(context, FilePath.of("/Untitled.card"), "", untitled = true)
    }

    private fun module(vararg types: FileDocumentType) = object : EditorExtension {
        override val id = "test.cards"
        override val name = "Cards"
        override val apiVersion = EditorModuleApi.VERSION
        override fun install(host: EditorExtensionHost) = types.forEach(host::files)
    }

    private val cards = EditorProgram(
        "cards", "Cards",
        menuOrder = { state, rows -> listOf(rows.save.shownAs("Save card"), MenuItem("Shuffle") { (state.front as Card).put("shuffled") }) },
        searchables = { state -> listOfNotNull((state.front as? Card)?.let { SearchResult("Turn ${it.title}", "", SearchKind.COMMAND, Icons.File) { it.put("turned") } }) },
        pages = { listOf(PreferencesPage("Dealing", Icons.Settings, "How cards are dealt") { }) },
    )
    private val guests = ArrayList<GuestDocuments>()
    private val guest get() = guests.single()
    private val card get() = guest.front as Card

    /** What a load waits for, and whether it then fails. */
    private var ready = CompletableDeferred<Unit>().also { it.complete(Unit) }
    private var fails = false
    private var loads = 0

    private val tabs: GuestProgramTabs = GuestProgramTabs(scope, { window }, { _, _, _ -> }) { tabs ->
        loads++
        ready.await()
        check(!fails) { "the line is down" }
        lateinit var there: GuestWire
        val here = GuestWire(scope) { there.received(it) }
        there = GuestWire(scope) { here.received(it) }
        tabs.serve(here)
        val numbers = GuestNumbers(there, scope)
        val outer = GuestWindow(there, scope, numbers)
        val session = EditorSession(cards, listOf(module(cardType)), scope, dialogs, SessionHome.NOTHING, {}, DesktopHost(Dispatchers.Unconfined), makeDocuments = { GuestDocuments(it, outer) })
        val state = session.documents as GuestDocuments
        guests += state
        GuestProgram(state, cards, there, numbers, scope) {}.start()
        here
    }
    private val type = tabs.type(GuestType(tabs, "test.card", "cards", Icons.File, listOf("card"), emptyList(), emptyList(), null))
    private val program = EditorProgram("notes", "Notes")
    private val window: HostDocuments = EditorSession(program, listOf(module(type)), scope, dialogs, SessionHome.NOTHING, {}, DesktopHost(Dispatchers.Unconfined)).documents
    private val front get() = window.front as GuestTab

    @AfterTest
    fun ends() = scope.cancel()

    /** What the guest shows is what the window has in front, as its view tells it once it shows. */
    private fun shows() {
        tabs.front(GuestShown.Document(assertNotNull(front.number)))
        settles()
    }

    private fun settles() = Snapshot.sendApplyNotifications()

    private fun fileOf(name: String, text: String): FilePath = FilePath.of(directory.root.resolve(name).also { it.writeText(text) }.path)

    @Test
    fun aFileOpensAsATabOfTheWindowAndOnceOnly() {
        assertEquals(0, loads, "nothing loads before a file needs it")
        val file = fileOf("ace.card", "ace")
        window.open(file)
        window.open(file)
        assertEquals(listOf("ace.card"), window.documents.map { it.title })
        assertEquals(file, front.file)
        shows()
        assertEquals("ace", card.text)
        assertEquals(1, loads)
    }

    @Test
    fun whatIsWrittenShowsInTheTabAndIsUndoneFromTheWindow() {
        window.new(type)
        shows()
        assertTrue(front.untitled)
        card.put("one")
        card.put("two")
        settles()
        assertTrue(front.dirty)
        val undo = assertNotNull(front.undo)
        assertEquals("Undo write two", undo.undoLabel)
        assertEquals(listOf("Write one", "Write two"), undo.history.map { it.name })
        undo.undo()
        assertEquals("one", card.text)
        assertEquals("Undo write one", front.undo?.undoLabel, "the window knows at once")
        front.undo?.jumpTo(0)
        assertFalse(front.dirty)
        assertTrue(front.undo!!.canRedo)
    }

    @Test
    fun savingWritesWhereThePersonSaysAndBothKnowTheName() {
        window.new(type)
        shows()
        card.put("king")
        val file = FilePath.of(directory.root.resolve("king.card").path)
        saveTo = file
        window.save(front)
        assertEquals("king", directory.root.resolve("king.card").readText())
        assertEquals(file, card.file)
        assertEquals("king.card", front.title)
        assertFalse(front.dirty)
        assertFalse(front.untitled)
    }

    @Test
    fun aSaveAskedForInTheProgramIsTheWindows() {
        window.new(type)
        shows()
        card.put("queen")
        saveTo = null
        var after = false
        guest.save(card) { after = true }
        assertFalse(after, "nothing was saved")
        saveTo = FilePath.of(directory.root.resolve("queen.card").path)
        guest.save(card) { after = true }
        assertTrue(after)
        assertEquals("queen", directory.root.resolve("queen.card").readText())
    }

    @Test
    fun closingAsksWhereWorkIsUnsaved() {
        window.new(type)
        shows()
        card.put("jack")
        window.close(front)
        assertNotNull(window.asking)
        assertEquals(1, guest.documents.size, "it stays until the person answers")
        window.open.drop(front)
        assertEquals(emptyList(), guest.documents.toList())
        assertEquals(emptyList(), window.documents.toList())
    }

    @Test
    fun aDocumentTheProgramOpensIsATabAndClosesFromEitherSide() {
        window.new(type)
        shows()
        front.commands().single { it.label == "Copy the card" }.action()
        assertEquals(2, window.documents.size)
        shows()
        assertEquals(guest.documents.last(), guest.front)
        guest.close(card)
        assertEquals(1, window.documents.size)
        assertEquals(1, guest.documents.size)
    }

    @Test
    fun itsMenuSearchKeysAndPagesAreTheWindowsOnceItIsLoaded() {
        assertEquals(emptyList(), tabs.finds())
        assertEquals(emptyList(), tabs.pages())
        window.new(type)
        shows()
        val rows = assertNotNull(rowsOf(window))
        val menu = tabs.menu(rows)
        assertEquals(listOf("Save card", "Shuffle"), menu.map { it.label })
        assertEquals(rows.save.shortcut, menu[0].shortcut)
        menu[1].action()
        assertEquals("shuffled", card.text)
        tabs.finds().single().run()
        assertEquals("turned", card.text)
        val key = front.keyActions.single()
        assertEquals(listOf(KeyChord(KeyCodes.B, control = true)), key.defaults)
        key.run()
        assertEquals("turned+", card.text)
        assertEquals("Undo write turned+", front.undo?.undoLabel)
        assertEquals(listOf("Dealing"), tabs.pages().map { it.title })
    }

    /** The rows the window's menu is of, as its program is given them. */
    private fun rowsOf(state: HostDocuments): HostMenu? {
        var given: HostMenu? = null
        val asks = EditorProgram("notes", "Notes", menuOrder = { _, rows -> rows.standard().also { given = rows } })
        com.isycat.editormodule.host.hostMenu(state, asks) {}
        return given
    }

    @Test
    fun filesOpenedTogetherShareOneLoad() {
        ready = CompletableDeferred()
        window.open(fileOf("one.card", "1"))
        window.open(fileOf("two.card", "2"))
        assertEquals(1, loads)
        ready.complete(Unit)
        assertEquals(setOf("one.card", "two.card"), window.documents.map { it.title }.toSet())
        assertEquals(1, loads)
    }

    @Test
    fun aLoadThatFailedIsSaidAndTriedAgain() {
        fails = true
        ready = CompletableDeferred()
        window.new(type)
        assertEquals(1, window.documents.size, "its tab shows at once")
        ready.complete(Unit)
        assertEquals(emptyList(), window.documents.toList())
        assertEquals("Untitled does not open: the line is down", window.problem)
        val file = fileOf("ten.card", "10")
        window.open(file)
        assertTrue("the line is down" in window.problem.orEmpty(), window.problem)
        fails = false
        window.open(file)
        assertEquals(listOf("ten.card"), window.documents.map { it.title })
        assertEquals(3, loads)
    }

    @Test
    fun aFileItCanNotReadSaysWhyInItsWords() {
        window.open(fileOf("old.card", "torn"))
        assertEquals(emptyList(), window.documents.toList())
        assertEquals("old.card does not open: it is torn", window.problem)
    }

    @Test
    fun aNewTabClosedBeforeItLoadsLeavesNothing() {
        ready = CompletableDeferred()
        window.new(type)
        assertEquals("Untitled", front.title)
        window.close(front)
        ready.complete(Unit)
        assertEquals(emptyList(), window.documents.toList())
        assertEquals(emptyList(), guest.documents.toList())
        assertNull(window.problem)
    }

    @Test
    fun workKeptFromACrashComesBackInTheProgram() {
        window.new(type)
        shows()
        card.put("seven")
        val copy = FilePath.of(directory.root.resolve("1.card").path)
        kotlinx.coroutines.runBlocking {
            assertNotNull(front.crashCopy()).write(window.platform.files, copy)
            val back = assertNotNull(type.recover(window.documentContext, copy, null)) as GuestTab
            assertTrue(back.dirty && back.untitled)
            assertEquals("seven", (guest.documents.last() as Card).text)
        }
    }

    @Test
    fun anIconCrossesWhole() {
        val written = IconsWritten()
        val read = IconsRead()
        for (icon in listOf(Icons.File, Icons.Settings, Icons.File, null)) {
            val there = read.read(MessageReader(MessageWriter().apply { written.write(icon, this) }.toBytes()))
            assertEquals(icon?.name, there?.name)
            // Its groups stand in one more, which changes nothing of what shows.
            assertEquals(icon?.root, there?.root?.single())
            assertEquals(icon?.viewportWidth, there?.viewportWidth)
        }
    }
}
