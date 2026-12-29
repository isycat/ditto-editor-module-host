package com.isycat.editormodule.host

import com.isycat.editormodule.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext
import toolkit.appshell.keys.KeyDeclaration
import toolkit.appshell.keys.KeyHold
import toolkit.files.FilePath
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A window's keys go in one order on every target, and a field typed in in one window has no say over another's. */
class InputRouterTest {
    private val delete = KeyChord(KeyCodes.DELETE)
    private var deleted = 0
    private val erase = KeyDeclaration("test.erase", "Erase", "Erases the line", KeyContext("test.lines", "Lines"), listOf(delete))
    private val ctrlK = KeyChord(KeyCodes.K, control = true)
    private val ctrlC = KeyChord(KeyCodes.C, control = true)
    private var commented = 0
    private val comment = KeyDeclaration("test.comment", "Comment", "Comments the line out", KeyContext("test.lines", "Lines"), listOf(ctrlK.copy(then = ctrlC)))

    private suspend fun documents(): HostDocuments {
        val host = MemoryHost()
        val file = FilePath.of("/notes/today.line")
        host.files.files[file] = "first".encodeToByteArray()
        val module = LineModule("test.keys", read = { context, at -> context.files.read(at).decodeToString() }, write = { _, _, _ -> }) {
            listOf(KeyAction(erase) { deleted++ }, KeyAction(comment) { commented++ })
        }
        val documents = HostDocuments("Lines", HostExtensions.of(listOf(module)), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = host)
        documents.open(file)
        return documents
    }

    /** Tab held down repeats its press. */
    @Test
    fun tabHeldDownTurnsThePanelsOverOnce() = runTest {
        val documents = documents()
        var turned = 0
        documents.windowAreas[null] = object : WindowAreas {
            override fun turn(step: Int) = false
            override fun hidePanels() = true.also { turned++ }
        }
        val text = TextFocus()
        val keys = InputRouter(documents, text) {}
        val tab = KeyChord(KeyCodes.TAB)
        fun down(): Boolean {
            keys.tapped(KeyCodes.TAB, down = true, held = emptySet(), at = 0, altGraph = false)
            return keys.only(tab)
        }
        fun up() = keys.tapped(KeyCodes.TAB, down = false, held = emptySet(), at = 0, altGraph = false)
        repeat(4) { assertTrue(down()) }
        assertEquals(1, turned)
        up()
        assertTrue(down())
        assertEquals(2, turned)
        up()
        // Pressed in a field, which the keyboard leaves while it is held.
        keys.tapped(KeyCodes.TAB, down = true, held = emptySet(), at = 0, altGraph = false)
        repeat(3) { assertFalse(down()) }
        assertEquals(2, turned)
        up()
        assertTrue(down())
        assertEquals(3, turned)
    }

    @Test
    fun ctrlShiftTBringsTheClosedTabsBackWhereTheyStood() = runTest {
        val documents = documents()
        val files = (documents.platform as MemoryHost).files.files
        val (first, second, third) = listOf("today", "second", "third").map { FilePath.of("/notes/$it.line") }
        for (file in listOf(second, third)) {
            files[file] = "first".encodeToByteArray()
            documents.open(file)
        }
        val back = KeyChord(KeyCodes.T, control = true, shift = true)
        val keys = InputRouter(documents, TextFocus()) {}
        fun open() = documents.documents.map { it.file }
        documents.close(documents.documents[1])
        documents.close(documents.documents[0])
        assertEquals(listOf<FilePath?>(third), open())
        assertTrue(keys.only(back))
        assertEquals(listOf<FilePath?>(first, third), open(), "the one closed last, where it stood")
        assertEquals(first, documents.front?.file)
        assertTrue(keys.only(back))
        assertEquals(listOf<FilePath?>(first, second, third), open(), "then the one before it")
        assertFalse(keys.only(back), "none left")
        // One whose file has gone, or that is open again, is passed over.
        documents.close(documents.documents[0])
        documents.close(documents.documents[0])
        documents.close(documents.documents[0])
        files.remove(third)
        documents.open(second)
        assertTrue(keys.only(back))
        assertEquals(setOf<FilePath?>(first, second), open().toSet())
    }

    @Test
    fun noKeyNorCommandReachesTheProgramWhileItStillOpensWhatItShows() = runTest {
        val documents = documents()
        val keys = InputRouter(documents, TextFocus()) {}
        documents.waitingFor = "the project"
        assertFalse(documents.takesInput)
        assertFalse(keys.only(delete), "the document's own key acts on nothing")
        assertFalse(keys.first(ctrlK), "a chord's first key waits for no second")
        assertEquals(null, keys.pending)
        assertEquals(0, deleted)
        assertFalse(perform(documents, com.isycat.editormodule.Command.SHORTCUTS), "nor does a command of the program's run")
        assertFalse(documents.shortcutsOpen)
        assertFalse(perform(documents, com.isycat.editormodule.Command.CLOSE_TAB))
        assertEquals(1, documents.documents.size, "its document stays open")
        documents.waitingFor = null
        assertTrue(keys.only(delete), "all of it comes back as the opening ends")
        assertEquals(1, deleted)
        assertTrue(perform(documents, com.isycat.editormodule.Command.SHORTCUTS))
        assertTrue(documents.shortcutsOpen)
    }

    @Test
    fun aFieldTypedInInOneWindowLeavesAnotherWindowsTextKeysToIt() = runTest {
        val documents = documents()
        val a = InputRouter(documents, TextFocus()) {}
        val b = InputRouter(documents, TextFocus()) {}
        val field = Any()
        a.text.entered(field)
        assertFalse(a.only(delete), "window A's field has Delete")
        assertEquals(0, deleted)
        assertTrue(b.only(delete), "window B's document takes Delete")
        assertEquals(1, deleted)
        assertFalse(TextFocus.typing, "the keys are in B's window, where nothing is typed in")
        assertFalse(a.first(delete))
        assertTrue(TextFocus.typing, "and back in A's")
    }

    @Test
    fun aKeyThatTypesTextIsTheFieldsWhileOneIsTypedIn() = runTest {
        val space = KeyChord(KeyCodes.SPACE)
        val typed = KeyDeclaration("test.typed", "Typed", "Acts on Space", KeyContext("test.lines", "Lines"), listOf(space))
        var acted = 0
        val module = LineModule("test.space", read = { context, at -> context.files.read(at).decodeToString() }, write = { _, _, _ -> }) {
            listOf(KeyAction(typed) { acted++ })
        }
        val host = MemoryHost()
        val file = FilePath.of("/notes/space.line")
        host.files.files[file] = "first".encodeToByteArray()
        val documents = HostDocuments("Lines", HostExtensions.of(listOf(module)), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = host)
        documents.open(file)
        val keys = InputRouter(documents, TextFocus()) {}
        keys.text.entered(Any())
        for (chord in listOf(space, KeyChord(KeyCodes.W), KeyChord(KeyCodes.W, shift = true), KeyChord(KeyCodes.DIGIT_1), KeyChord(KeyCodes.PERIOD))) {
            assertFalse(keys.only(chord), "$chord types into the field")
        }
        assertEquals(0, acted, "Space typed a space, and ran nothing")
        val nothingTyped = InputRouter(documents, TextFocus()) {}
        assertTrue(nothingTyped.only(space), "with no field typed in, Space runs its key")
        assertEquals(1, acted)
    }

    @Test
    fun aModulesOwnViewIsToldNoKeyAFieldTypes() = runTest {
        val documents = documents()
        val space = KeyChord(KeyCodes.SPACE)
        documents.settings.keymap.assign(com.isycat.editormodule.Command.COPY, space)
        val keys = InputRouter(documents, TextFocus()) {}
        val context = documents.moduleContext
        keys.first(delete)
        assertTrue(context.runs(com.isycat.editormodule.Command.COPY, space), "a panel's own Copy, with no field typed in")
        keys.text.entered(Any())
        assertFalse(context.runs(com.isycat.editormodule.Command.COPY, space), "Space typed into the field is the field's")
    }

    @Test
    fun aFieldStillTypedInHasItsKeysAgainOnceOneOverItIsGone() = runTest {
        val documents = documents()
        val keys = InputRouter(documents, TextFocus()) {}
        val under = Any()
        val over = Any()
        keys.text.entered(under)
        keys.text.entered(over)
        keys.text.left(over)
        assertFalse(keys.only(delete), "Delete is the field's under the one that went")
        assertEquals(0, deleted)
        keys.text.left(under)
        assertTrue(keys.only(delete))
    }

    @Test
    fun beforeWhatHasTheKeyboardOnlyTheProgramsOwnCommandsAreTaken() = runTest {
        val documents = documents()
        val keys = InputRouter(documents, TextFocus()) {}
        assertFalse(keys.first(delete), "a focused panel sees Delete first")
        assertEquals(0, deleted)
        assertTrue(keys.last(delete), "the document takes what nothing took")
        assertEquals(1, deleted)
        val shortcuts = documents.settings.keymap.chords(com.isycat.editormodule.Command.SHORTCUTS).first()
        assertTrue(keys.first(shortcuts), "the program's own command acts whatever has the keyboard")
        assertTrue(documents.shortcutsOpen)
    }

    @Test
    fun aTwoKeyChordsKeysAreTakenFirstAndTheSecondRunsWhatTheTwoRun() = runTest {
        val documents = documents()
        val keys = InputRouter(documents, TextFocus()) {}
        assertTrue(keys.first(ctrlK), "Ctrl+K waits for the key after it, before what has the keyboard sees it")
        assertEquals(ctrlK, keys.pending)
        assertTrue(keys.first(ctrlC), "Ctrl+C after it is the chord's, not a copy")
        assertEquals(1, commented)
        assertEquals(null, keys.pending)
        assertFalse(keys.first(ctrlC), "Ctrl+C alone goes on to what has the keyboard")
        assertTrue(keys.first(ctrlK))
        assertTrue(keys.first(delete), "a key after Ctrl+K that makes no chord is taken, running nothing, as in VS Code")
        assertEquals(0, deleted)
        assertEquals(1, commented)
    }

    @Test
    fun aDoubleTappedShiftRunsWhatItIsBoundTo() = runTest {
        val documents = documents()
        var searched = 0
        val keys = InputRouter(documents, TextFocus()) { searched++ }
        documents.settings.keymap.assign(com.isycat.editormodule.Command.QUICK_SEARCH, KeyChord.doubleTap(KeyCodes.SHIFT))
        val steps = listOf(true to 0L, false to 80L, true to 200L, false to 280L)
        assertEquals(listOf(false, false, false, true), steps.map { (down, at) -> keys.tapped(KeyCodes.SHIFT, down, if (down) setOf(KeyCodes.SHIFT) else emptySet(), at) })
        assertEquals(1, searched)
    }

    @Test
    fun quickSearchsOwnKeyPutsItAwayWhileItShowsWhateverItIsBoundTo() = runTest {
        val documents = documents()
        var searched = 0
        var dismissed = 0
        val text = TextFocus()
        val keys = InputRouter(documents, text) { searched++ }
        // Bound to Ctrl+Space on every system: macOS's default, Cmd+K, would start this module's Cmd+K Cmd+C instead.
        val searchKey = KeyChord(KeyCodes.SPACE, control = true)
        documents.settings.keymap.assign(com.isycat.editormodule.Command.QUICK_SEARCH, searchKey)
        assertTrue(keys.first(searchKey))
        assertEquals(1, searched, "pressed with quick search away, it opens")
        // Quick search shows, its field typed in.
        documents.searchDismiss = { dismissed++ }
        val field = Any()
        text.entered(field)
        assertTrue(keys.first(searchKey), "taken before quick search's field sees it")
        assertEquals(1, searched)
        assertEquals(1, dismissed, "pressed again, it puts quick search away")
        // Bound to a double tap of Shift instead, the tap puts it away too.
        documents.settings.keymap.assign(com.isycat.editormodule.Command.QUICK_SEARCH, KeyChord.doubleTap(KeyCodes.SHIFT))
        listOf(true to 0L, false to 80L, true to 200L, false to 280L).forEach { (down, at) ->
            keys.tapped(KeyCodes.SHIFT, down, if (down) setOf(KeyCodes.SHIFT) else emptySet(), at)
        }
        assertEquals(2, dismissed)
        documents.searchDismiss = null
        text.left(field)
        listOf(true to 1_000L, false to 1_080L, true to 1_200L, false to 1_280L).forEach { (down, at) ->
            keys.tapped(KeyCodes.SHIFT, down, if (down) setOf(KeyCodes.SHIFT) else emptySet(), at)
        }
        assertEquals(2, searched, "with quick search away again, it opens")
    }

    private val complete = KeyChord(KeyCodes.SPACE, control = true)
    private var completes = true
    private var completed = 0

    /** A document in front with a key of its own on [complete], heard from the window or only [fromWindow] false from its text. */
    private suspend fun completing(fromWindow: Boolean = true): HostDocuments {
        val declared = KeyDeclaration("test.complete", "Complete", "Completes the word", KeyContext("test.lines", "Lines"), listOf(complete))
        val module = LineModule("test.complete", read = { context, at -> context.files.read(at).decodeToString() }, write = { _, _, _ -> }) {
            listOf(KeyAction(declared, enabled = { completes }, fromWindow = fromWindow) { completed++ })
        }
        val host = MemoryHost()
        val file = FilePath.of("/notes/complete.line")
        host.files.files[file] = "first".encodeToByteArray()
        val documents = HostDocuments("Lines", HostExtensions.of(listOf(module)), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = host)
        documents.settings.keymap.assign(com.isycat.editormodule.Command.QUICK_SEARCH, complete)
        documents.open(file)
        return documents
    }

    @Test
    fun aKeyOfTheDocumentsOwnIsItsBeforeItIsTheProgramsCommand() = runTest {
        val documents = completing()
        var searched = 0
        val keys = InputRouter(documents, TextFocus()) { searched++ }
        assertFalse(keys.first(complete), "the document's text sees its own key")
        assertTrue(keys.last(complete), "and where the text has not the keyboard, the window hears it for the document")
        assertEquals(1 to 0, completed to searched)
        completes = false
        assertTrue(keys.first(complete), "an action that cannot act now leaves its key to the program")
        completes = true
        keys.text.entered(Any())
        assertTrue(keys.first(complete), "a field typed in has the keyboard, not the document")
        assertEquals(1 to 2, completed to searched)
    }

    @Test
    fun aKeyTheTextLetThroughGoesOnToTheProgramsCommand() = runTest {
        val documents = completing(fromWindow = false)
        var searched = 0
        val keys = InputRouter(documents, TextFocus()) { searched++ }
        assertFalse(keys.first(complete))
        assertTrue(keys.last(complete), "its action is heard only from its text")
        assertEquals(0 to 1, completed to searched)
    }

    @Test
    fun theProgramsUseOfAKeyIsKnownToTheWindow() = runTest {
        val documents = completing()
        val keys = InputRouter(documents, TextFocus()) {}
        val f12 = keyDown(androidx.compose.ui.input.key.Key.F12)
        assertFalse(keys.binds(f12), "nothing in the program is on F12")
        val declared = documents.front!!.keyActions.single()
        documents.settings.keymap.assign(declared, KeyChord(KeyCodes.F12), listOf(declared))
        assertTrue(keys.binds(f12), "the document's own action is")
        completes = false
        assertFalse(keys.binds(f12), "but cannot act now")
        completes = true
        documents.preferencesOpen = true
        assertFalse(keys.binds(f12), "Preferences is over the document")
        documents.settings.keymap.assign(com.isycat.editormodule.Command.SHORTCUTS, KeyChord(KeyCodes.F12))
        assertTrue(keys.binds(f12), "a command of the program's acts wherever")
    }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun keyDown(key: androidx.compose.ui.input.key.Key) = androidx.compose.ui.input.key.KeyEvent(key, androidx.compose.ui.input.key.KeyEventType.KeyDown)

    private suspend fun inspecting(said: MutableList<String>): HostDocuments {
        val host = MemoryHost()
        val file = FilePath.of("/notes/inspect.line")
        host.files.files[file] = "first".encodeToByteArray()
        val inspect = KeyDeclaration("test.inspect", "Inspect", "Looks into it", KeyContext("test.lines", "Lines"), listOf(alt))
        val module = LineModule("test.alt", read = { context, at -> context.files.read(at).decodeToString() }, write = { _, _, _ -> }) {
            listOf(KeyAction(inspect, hold = KeyHold({ said += "pressed" }, { said += "cancelled" }) { said += "released" }) { said += "ran" })
        }
        return HostDocuments("Lines", HostExtensions.of(listOf(module)), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = host).also { it.open(file) }
    }

    private val alt = KeyChord.alone(KeyCodes.ALT)

    private fun InputRouter.alt(down: Boolean) = tapped(KeyCodes.ALT, down, if (down) setOf(KeyCodes.ALT) else emptySet(), 0)

    @Test
    fun anActionBoundToAltAloneHearsItPressedAndReleased() = runTest {
        val said = ArrayList<String>()
        val keys = InputRouter(inspecting(said), TextFocus()) {}
        assertTrue(keys.alt(true), "taken from the system")
        assertEquals(listOf("pressed"), said)
        assertTrue(keys.alt(false))
        assertEquals(listOf("pressed", "released"), said)
        said.clear()
        keys.alt(true)
        assertFalse(keys.tapped(KeyCodes.ENTER, true, setOf(KeyCodes.ALT), 10), "Alt+Enter is its own")
        keys.keyboardLeft()
        assertEquals(listOf("pressed", "cancelled"), said)
    }

    @Test
    fun altAloneDoesNothingInAFieldNorWhileAShortcutIsRecorded() = runTest {
        val said = ArrayList<String>()
        val text = TextFocus()
        val keys = InputRouter(inspecting(said), text) {}
        val field = Any()
        text.entered(field)
        assertTrue(keys.alt(true), "bound, it opens no menu of the system's from a field either")
        assertTrue(keys.alt(false))
        text.left(field)
        toolkit.appshell.keys.KeyRecording.active = true
        try {
            assertFalse(keys.alt(true), "it is what is recorded")
            assertFalse(keys.alt(false))
        } finally {
            toolkit.appshell.keys.KeyRecording.active = false
        }
        assertEquals(emptyList(), said)
        keys.alt(true)
        assertEquals(listOf("pressed"), said)
    }

    @Test
    fun aCommandThatOnlyRunsDoesSoAsAltIsLetGoAlone() = runTest {
        val documents = documents()
        var searched = 0
        val keys = InputRouter(documents, TextFocus()) { searched++ }
        assertFalse(keys.alt(true), "unbound, it is the system's")
        assertFalse(keys.alt(false))
        documents.settings.keymap.assign(com.isycat.editormodule.Command.QUICK_SEARCH, alt)
        keys.alt(true)
        assertEquals(0, searched)
        keys.alt(false)
        assertEquals(1, searched)
        keys.alt(true)
        keys.interrupted()
        keys.alt(false)
        assertEquals(1, searched, "Alt with a click is not Alt alone")
    }

    @Test
    fun altWithinATwoKeyChordIsNotAltAlone() = runTest {
        val said = ArrayList<String>()
        val documents = documents()
        val keys = InputRouter(documents, TextFocus()) { said += "searched" }
        documents.settings.keymap.assign(com.isycat.editormodule.Command.QUICK_SEARCH, KeyChord.alone(KeyCodes.CONTROL))
        assertTrue(keys.first(ctrlK))
        assertFalse(keys.tapped(KeyCodes.CONTROL, true, setOf(KeyCodes.CONTROL), 0))
        assertTrue(keys.first(ctrlC))
        keys.tapped(KeyCodes.CONTROL, false, emptySet(), 50)
        assertEquals(1, commented)
        assertEquals(emptyList(), said)
    }
}
