@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.snapshots.Snapshot
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.BrowserHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.sample.NoteModule
import kotlin.random.Random
import kotlin.random.nextUInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import androidx.compose.ui.geometry.Offset
import com.isycat.editormodule.Carried
import com.isycat.editormodule.CarryTarget
import com.isycat.editormodule.DropEffect
import com.isycat.editormodule.LetGo
import com.isycat.editormodule.host.WindowCarry
import toolkit.files.FilePath

/** Files dropped on a page: what takes them, and what of them is kept among the origin's files, which these tests write. */
class PageDropsTest {
    private val host = BrowserHost()
    private val computer = BrowserComputerFiles(host)
    private val dialogs = BrowserDialogs(host, computer)
    private val state: HostDocuments = pageSession(
        EditorProgram("drops", "Drops") {}, listOf(NoteModule()), CoroutineScope(Dispatchers.Unconfined), dialogs,
        HostSettings(null, Command.STANDARD, EditorProgram.SCOPES), host,
    ) { it.standardDocuments() }.documents

    // The origin's files outlive a test, so each has names of its own.
    private val own = Random.nextUInt().toString()

    private class Album(private val note: EditorDocument, private val takes: Boolean) : EditorDocument by note {
        val given = mutableListOf<FilePath>()
        override val dropPatterns = listOf("*.png")
        override fun dropped(files: List<FilePath>): Boolean = takes.also { given += files }
    }

    private fun album(takes: Boolean): Album {
        state.new(NoteModule.NoteType)
        return Album(state.front!!, takes).also(state::show)
    }

    /** Drops [files] and waits until those that open show. */
    private suspend fun drop(vararg files: ComputerFile) = withContext(Dispatchers.Default) {
        // Nothing composes here, which otherwise tells of what changed.
        val telling = launch { while (true) { Snapshot.sendApplyNotifications(); delay(5) } }
        takeDropped(files.toList(), state, dialogs, computer)
        withTimeout(10_000) { while (state.opening.isNotEmpty()) delay(5) }
        telling.cancel()
    }

    private fun file(name: String, text: String = "note: $name") = ComputerFile(name, textFile(name, text, false))

    private suspend fun textAt(path: String) = host.files.read(FilePath.of(path)).decodeToString()

    private suspend fun there(path: String) = host.files.kind(FilePath.of(path)) != null

    @Test
    fun picturesDroppedWithADeckAreKeptBesideItUnderTheirOwnNames() = runTest {
        drop(file("$own.note"), file("$own.png", "first"))
        assertEquals("/$own.note", state.front?.file?.text)
        assertEquals("first", textAt("/$own.png"))
        assertNull(state.problem)

        // Its names are taken now: another drop of them has a directory of its own, so the deck still names its pictures.
        drop(file("$own.png", "second"), file("$own.note"))
        assertEquals("/$own/$own.note", state.front?.file?.text)
        assertEquals("second", textAt("/$own/$own.png"))
        assertEquals("first", textAt("/$own.png"), "what was kept there is not written over")
    }

    @Test
    fun theDocumentInFrontIsGivenThePicturesKept() = runTest {
        val album = album(takes = true)
        drop(file("$own.png", "cat"), file("$own.txt"))
        assertEquals(listOf("/$own.png"), album.given.map { it.text })
        assertEquals("cat", textAt("/$own.png"))
        assertTrue(!there("/$own.txt"), "what it does not take is not copied")
        assertNull(state.problem)
    }

    @Test
    fun whatNothingTakesIsNotKept() = runTest {
        val album = album(takes = false)
        drop(file("$own.png"))
        assertEquals(1, album.given.size)
        assertEquals("Drops opens .note files: $own.png is none of them", state.problem)
        assertTrue(!there("/$own.png"))
        state.front = null
        drop(file("$own.png"))
        assertTrue(!there("/$own.png"))
    }


    @Test
    fun aTargetHearsWhereFilesAreAndIsGivenThemKept() = runTest {
        val table = Table()
        state.new(NoteModule.NoteType)
        val note = state.front!!
        state.show(object : EditorDocument by note { override val carryTarget = table })
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val carry = WindowCarry(state, EditorProgram("drops", "Drops") {}, scope)
        val drops = PageDrops({ carry }, { what, target, at -> scope.launch { takeLetGo(what, target, at, state, computer) } }, { error("the target has them") })
        val stop = drops.listen()
        try {
            val scale = kotlinx.browser.window.devicePixelRatio.toFloat()
            assertTrue(drag("dragenter", "$own.png", 40) && drag("dragover", "$own.png", 40), "the page takes it")
            assertEquals("null 1 [image/png]", table.known, "as much as the browser tells")
            assertEquals(Offset(40f, 20f) * scale, table.at)
            assertTrue(drops.over && carry.targeted)
            drag("dragover", "$own.png", 5)
            drag("drop", "$own.png", 5)
            assertEquals(1, table.lefts, "let go where it does nothing")
            assertTrue(!carry.targeted)

            drag("dragenter", "$own.png", 40)
            drag("dragover", "$own.png", 40)
            drag("drop", "$own.png", 40)
            withContext(Dispatchers.Default) { withTimeout(10_000) { while (table.given == null) delay(5) } }
            assertEquals("/$own.png", table.given)
            assertEquals("in it", textAt("/$own.png"))
            assertEquals(1, table.lefts)
        } finally {
            stop()
        }
    }

    @Test
    fun aDirectoryIsKeptWithAllItHoldsAndGoesWhereNothingTakesIt() = runTest {
        val directory = ComputerDirectory(own, entryOf(own))
        val table = Table()
        takeLetGo(PageLetGo(emptyList(), listOf(directory), null), table, Offset.Zero, state, computer)
        assertNull(state.problem)
        assertEquals("/$own (copy)", table.given)
        assertEquals("b", textAt("/$own (copy)/a/b.txt"))
        table.takes = false
        takeLetGo(PageLetGo(emptyList(), listOf(directory), null), table, Offset.Zero, state, computer)
        assertEquals("/$own (copy) 2", table.given)
        assertTrue(!there("/$own (copy) 2"))
    }

    private class Table : CarryTarget {
        var takes = true
        var known: String? = null
        var at: Offset? = null
        var given: String? = null
        var lefts = 0
        override fun over(what: Carried, at: Offset): DropEffect {
            known = "${what.files} ${what.count} ${what.kinds}"
            this.at = at
            return if (at.x < 20) DropEffect.NONE else DropEffect.COPY
        }
        override fun left() { lefts++ }
        override fun dropped(what: LetGo, at: Offset): Boolean = takes.also { given = (what.files + what.directories).single().text }
    }

    @Test
    fun aFileThatCannotBeReadIsSaidAndTheRestOpens() = runTest {
        drop(file("$own.note"), ComputerFile("$own pictures", textFile("$own pictures", "", true)))
        assertEquals("/$own.note", state.front?.file?.text)
        assertTrue(state.problem.orEmpty().startsWith("$own pictures could not be read: "), "says ${state.problem}")
        assertTrue(!there("/$own pictures"), "no empty file is left of it")
    }
}

/** A file of [text] as the browser hands one over; one it can't read, as a directory, where [broken]. */
private fun textFile(name: String, text: String, broken: Boolean): JsAny = js(
    """(() => {
        if (!broken) return new File([text], name);
        return { name, arrayBuffer: () => Promise.reject(new DOMException('gone', 'NotReadableError')) };
    })()""",
)

/** Tells the page of a drag of a picture called [name], [x] from its left and 20 from its top; whether the page took it from the browser. */
private fun drag(type: String, name: String, x: Int): Boolean = js(
    """(() => {
        const data = new DataTransfer();
        data.items.add(new File(['in it'], name, { type: 'image/png' }));
        const event = new DragEvent(type, { dataTransfer: data, clientX: x, clientY: 20, bubbles: true, cancelable: true, composed: true });
        document.body.dispatchEvent(event);
        return event.defaultPrevented;
    })()""",
)

/** A directory called [name] as the browser hands one over as it is dropped: with a/b.txt in it, told in two parts. */
private fun entryOf(name: String): JsAny = js(
    """(() => {
        const directory = (name, entries) => ({ name, isDirectory: true, createReader: () => {
            const left = [...entries];
            return { readEntries: (done) => done(left.splice(0, 1)) };
        } });
        const file = (name) => ({ name, isDirectory: false, file: (done) => done(new File([name[0]], name)) });
        return directory(name, [file('c.txt'), directory('a', [file('b.txt')])]);
    })()""",
)
