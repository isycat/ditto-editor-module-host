package com.isycat.editormodule.host

import androidx.compose.ui.geometry.Offset
import com.isycat.editormodule.Carried
import com.isycat.editormodule.CarryTarget
import com.isycat.editormodule.DropEffect
import com.isycat.editormodule.LetGo
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.sample.NoteModule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath

/** What is carried over a window before it is let go goes to what shows there: a document, the start, or a tab it rests on. */
class WindowCarryTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val documents = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
    private val said = mutableListOf<String>()
    private val files = Carried(listOf(FilePath.of("/cat.png")), emptyList())
    private val at = Offset(300f, 200f)

    private inner class Target(private val name: String) : CarryTarget {
        override fun over(what: Carried, at: Offset): DropEffect {
            said += "$name over ${at.x.toInt()}"
            return if (at.x < 100) DropEffect.NONE else DropEffect.LINK
        }
        override fun left() { said += "$name left" }
        override fun dropped(what: LetGo, at: Offset): Boolean = said.add("$name has ${what.text ?: what.files.size}")
    }

    private fun document(name: String): EditorDocument {
        documents.new(NoteModule.NoteType)
        val note = documents.front!!
        val target = Target(name)
        return object : EditorDocument by note { override val carryTarget = target }.also { documents.replace(note, it) }
    }

    private fun TestScope.carry() = WindowCarry(documents, EditorProgram("notes", "Notes", startCarryTarget = { Target("start") }), this)

    @Test
    fun theTargetOfWhatShowsHearsOfItAndIsGivenIt() = runTest {
        val carry = carry()
        assertEquals(DropEffect.LINK, carry.over(files, at))
        document("one")
        assertEquals(DropEffect.NONE, carry.over(files, Offset(50f, 0f)))
        assertTrue(carry.targeted)
        assertFalse(carry.dropped(LetGo(files.files!!), Offset(50f, 0f)), "not where it answers no")
        assertFalse(carry.targeted)
        assertEquals(listOf("start over 300", "start left", "one over 50", "one over 50", "one left"), said)
        said.clear()
        assertTrue(carry.dropped(LetGo(emptyList(), text = "words"), at))
        assertEquals(listOf("one over 300", "one has words"), said, "and no left")
        assertNull(documents.problem)
    }

    @Test
    fun aTabRestedOnShowsAndItsTargetHearsAtOnce() = runTest {
        val one = document("one")
        val two = document("two")
        val carry = carry()
        carry.tabAt = { if (it.y < 40f) one else null }
        carry.over(files, Offset(300f, 10f))
        advanceTimeBy(500)
        carry.over(files, at)
        advanceTimeBy(500)
        assertEquals(two, documents.front, "it went on before the tab showed")
        said.clear()
        carry.over(files, Offset(300f, 10f))
        advanceTimeBy(400)
        carry.over(files, Offset(310f, 10f))
        advanceTimeBy(250)
        assertEquals(one, documents.front, "moving on the tab is resting on it")
        assertEquals(listOf("two over 300", "two over 310", "two left", "one over 310"), said)
        carry.left()
        carry.over(files, Offset(300f, 10f))
        carry.left()
        documents.show(two)
        advanceTimeBy(1000)
        assertEquals(two, documents.front, "it left before")
    }

    @Test
    fun aDocumentsOwnCarryLightsTheTabThatTakesItAndShowsItAfterARest() = runTest {
        val one = document("one")
        val two = document("two")
        val three = document("three")
        val carry = carry()
        carry.tabAt = { if (it.y >= 40f) null else if (it.x < 100f) one else if (it.x < 200f) two else three }
        val tabs = carry.tabsFor(three)
        assertNull(tabs.over(at))
        assertEquals(three, carry.carrier)
        assertNull(tabs.over(Offset(50f, 10f)) { it !== one }, "not where it is refused")
        assertNull(carry.lit)
        advanceTimeBy(1000)
        assertEquals(three, documents.front, "nor does that come forward")
        assertEquals(two, tabs.over(Offset(150f, 10f)) { it !== one })
        assertEquals(two, carry.lit)
        advanceTimeBy(500)
        assertEquals(three, documents.front)
        advanceTimeBy(150)
        assertEquals(two, documents.front)
        assertNull(tabs.over(Offset(250f, 10f)), "its own tab takes nothing")
        advanceTimeBy(650)
        assertEquals(three, documents.front, "and brings it back")
        tabs.over(Offset(150f, 10f))
        carry.tabsFor(one).left()
        assertEquals(two, carry.lit, "another document's end is not its own")
        tabs.left()
        advanceTimeBy(1000)
        assertEquals(three, documents.front, "let go before it rested")
        assertNull(carry.lit)
        assertNull(carry.carrier)
        assertTrue(said.isEmpty(), "what takes files hears nothing of it: $said")
    }

    @Test
    fun aTargetWhoseDocumentClosedMeanwhileTakesNothing() = runTest {
        val one = document("one")
        val carry = carry()
        carry.over(files, at)
        val target = carry.letGo()!!
        documents.close(one)
        said.clear()
        assertFalse(target.dropped(LetGo(files.files!!), at))
        assertEquals(emptyList(), said)
    }

    @Test
    fun withNoTargetFilesOpenAsBeforeAndTextDoesNothing() = runTest {
        documents.new(NoteModule.NoteType)
        val carry = carry()
        assertEquals(DropEffect.COPY, carry.over(files, at))
        assertFalse(carry.targeted)
        assertFalse(carry.dropped(LetGo(files.files!!), at))
        assertEquals("Notes opens .note files: cat.png is none of them", documents.problem)
        assertEquals(DropEffect.NONE, carry.over(Carried(emptyList(), emptyList(), text = true), at))
    }
}
