package toolkit.ui

import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.IntRect
import toolkit.bugs.BugReports
import toolkit.bugs.BugSource
import toolkit.bugs.PixelArea
import toolkit.text.Catalog
import toolkit.text.English
import toolkit.text.Languages
import toolkit.text.messageId
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import kotlin.io.path.exists
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * F12's bug report as a person files one, headless: the card opens on the window's picture with the keyboard in the
 * description, Enter files and Escape cancels, Shift+Enter starts a new line, and a drag keeps part of the picture.
 */
@OptIn(ExperimentalTestApi::class)
class BugReportLayerTest {
    private val root = Files.createTempDirectory("bug-reports")
    private val store = BugReports(root)
    private val reporter = BugReporter(CoroutineScope(Dispatchers.Swing), capture = { picture() }, filer = { store.filer }, source = { BugReports.source })

    init {
        BugReports.source = BugSource("editor", "abc1234", "the sample editor") { "/projects/witchy" }
    }

    @AfterTest
    fun forget() {
        BugReports.source = null
        Languages.current = English
    }

    private fun picture() = org.jetbrains.skia.Bitmap().apply {
        allocPixels(org.jetbrains.skia.ImageInfo.makeN32Premul(PICTURE_WIDTH, PICTURE_HEIGHT))
        erase(0xFF336699.toInt())
        setImmutable()
    }

    /** The reporter's work reaches the interface through AWT's queue, as F12 in a window does. */
    private fun settle() = java.awt.EventQueue.invokeAndWait {}

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    @Test
    fun onlyF12AloneStartsAReportAndNoneWhileAKeysPageRecords() {
        fun f12(ctrl: Boolean = false) = androidx.compose.ui.input.key.KeyEvent(Key.F12, androidx.compose.ui.input.key.KeyEventType.KeyUp, isCtrlPressed = ctrl)
        assertTrue(reporter.key(f12()))
        assertEquals(false, reporter.key(f12(ctrl = true)), "Ctrl+F12 is the program's")
        toolkit.appshell.keys.KeyRecording.active = true
        try {
            assertEquals(false, reporter.key(f12()), "the keys page records it")
        } finally {
            toolkit.appshell.keys.KeyRecording.active = false
        }
    }

    @Test
    fun theProgramsNameReadsInTheLanguageInUse() = runComposeUiTest {
        Languages.current = Catalog.of("de", listOf("${messageId("in {program}, kept on this computer", null)} = in { \$program }, bleibt hier\n${messageId("the sample editor", null)} = dem Beispieleditor"))
        setContent { BugReportLayer(reporter) }
        java.awt.EventQueue.invokeAndWait(reporter::start)
        settle()
        waitUntil { reporter.draft != null }
        onNodeWithText("in dem Beispieleditor, bleibt hier").assertExists()
        assertEquals("the sample editor", reporter.draft?.source?.name, "the report keeps the name in English")
    }

    @Test
    fun enterFilesWhatWasTypedWithTheWholePicture() = runComposeUiTest {
        setContent { BugReportLayer(reporter) }
        java.awt.EventQueue.invokeAndWait(reporter::start)
        settle()
        waitUntil { reporter.draft != null }
        onNode(hasSetTextAction()).performTextInput("The menu draws behind the view")
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { settle(); reporter.note != null }
        val note = assertNotNull(reporter.note)
        assertTrue(note.filed, note.text)
        val filed = assertNotNull(store.list().singleOrNull { store.directory(it.id).toString() == note.directory }, note.directory)
        assertNull(reporter.draft)
        assertEquals("The menu draws behind the view", filed.description)
        assertEquals("editor", filed.app)
        assertEquals("/projects/witchy", filed.project)
        assertEquals(PixelArea(0, 0, PICTURE_WIDTH, PICTURE_HEIGHT), filed.crop)
        assertTrue(store.directory(filed.id).resolve(BugReports.SCREENSHOT).exists())
        assertTrue(note.text.contains(note.directory!!), note.text)
        onNodeWithText("Bug report saved in ${note.directory}").assertExists()
    }

    @Test
    fun saveReportAndSubmitReportButtonsBothWork() = runComposeUiTest {
        var submittedDesc: String? = null
        var submittedApp: String? = null
        var submittedTo: String? = null
        BugReports.source = BugSource("editor", "abc1234", "the sample editor", reportsTo = "sample")
        val submitReporter = BugReporter(
            CoroutineScope(Dispatchers.Swing),
            capture = { picture() },
            filer = { store.filer },
            source = { BugReports.source },
            submitter = {
                toolkit.bugs.BugSubmitter { description, source, _, _, _, _, _, _ ->
                    submittedDesc = description
                    submittedApp = source.app
                    submittedTo = source.reportsTo
                    "https://dittospace.isy.cat/report/test123"
                }
            },
        )
        setContent { BugReportLayer(submitReporter) }
        java.awt.EventQueue.invokeAndWait(submitReporter::start)
        settle()
        waitUntil { submitReporter.draft != null }
        onNodeWithText("Save report").assertExists()
        onNodeWithText("Submit report").assertExists()
        onNode(hasSetTextAction()).performTextInput("Submit me to dittoSPACE")
        onNodeWithText("Submit report").performClick()
        waitUntil(timeoutMillis = 5_000) { settle(); submitReporter.note?.text == "Bug report opened in your browser" }
        assertEquals("Submit me to dittoSPACE", submittedDesc)
        assertEquals("editor", submittedApp)
        assertEquals("sample", submittedTo, "the project the program names")
        assertEquals(emptyList(), store.list(), "Submit does not write a local copy")
    }

    @Test
    fun escapeCancelsAndFilesNothing() = runComposeUiTest {
        setContent { BugReportLayer(reporter) }
        java.awt.EventQueue.invokeAndWait(reporter::start)
        settle()
        waitUntil { reporter.draft != null }
        onNode(hasSetTextAction()).performTextInput("never mind")
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertNull(reporter.draft)
        assertEquals(emptyList(), store.list())
    }

    @Test
    fun shiftEnterStartsANewLineAndAnEmptyReportIsNotFiled() = runComposeUiTest {
        setContent { BugReportLayer(reporter) }
        java.awt.EventQueue.invokeAndWait(reporter::start)
        settle()
        waitUntil { reporter.draft != null }
        val field = onNode(hasSetTextAction())
        field.performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertNotNull(reporter.draft, "Enter with nothing written files nothing")
        field.performTextInput("first")
        field.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Enter) } }
        field.performTextInput("second")
        waitForIdle()
        assertEquals("first\nsecond", reporter.draft?.description)
    }

    @Test
    fun aDragKeepsPartOfThePictureAndAClickTheWhole() = runComposeUiTest {
        setContent { BugReportLayer(reporter) }
        java.awt.EventQueue.invokeAndWait(reporter::start)
        settle()
        waitUntil { reporter.draft != null }
        val draft = reporter.draft!!
        // Across the picture's middle, drawn at its own size or smaller.
        onNodeWithTag(PICTURE_TAG).performMouseInput {
            val middle = center
            moveTo(middle - Offset(60f, 30f))
            press()
            moveTo(middle)
            moveTo(middle + Offset(60f, 30f))
            release()
        }
        waitForIdle()
        val crop = assertNotNull(draft.crop)
        assertTrue(crop.width in 100..PICTURE_WIDTH && crop.height in 40..PICTURE_HEIGHT, "kept $crop")
        assertTrue(IntRect(0, 0, PICTURE_WIDTH, PICTURE_HEIGHT).contains(crop.topLeft), "kept $crop")
        onNodeWithTag(PICTURE_TAG).performMouseInput { click(center) }
        waitForIdle()
        assertNull(draft.crop)
    }

    private companion object {
        const val PICTURE_WIDTH = 640
        const val PICTURE_HEIGHT = 360
    }

    @Test
    fun aMisspelledWordInTheDescriptionIsMarked() = runComposeUiTest {
        val checker = object : toolkit.ui.spell.SpellChecker {
            override val name = "test words"
            override fun misspelled(word: String) = word.lowercase() == "teh"
            override fun suggestions(word: String, limit: Int) = listOf("the")
            override fun addToDictionary(word: String) = Unit
        }
        toolkit.ui.spell.SpellChecking.use(checker)
        try {
            setContent { BugReportLayer(reporter) }
            java.awt.EventQueue.invokeAndWait(reporter::start)
            settle()
            waitUntil { reporter.draft != null }
            onNode(hasSetTextAction()).performTextInput("teh menu draws behind the view")
            waitUntil(timeoutMillis = 10_000) { onAllNodes(androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "1 misspelled")).fetchSemanticsNodes().isNotEmpty() }
            // A right click on the word offers its suggestion, Add to dictionary and Ignore; a click on the suggestion replaces it.
            onNode(hasSetTextAction()).performMouseInput { rightClick(androidx.compose.ui.geometry.Offset(6f, 8f)) }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Add to dictionary").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText("Ignore").assertExists()
            onNodeWithText("the").performClick()
            waitUntil(timeoutMillis = 10_000) { reporter.draft?.description == "the menu draws behind the view" }
        } finally {
            toolkit.ui.spell.SpellChecking.use(null)
        }
    }
}
