package toolkit.ui

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import toolkit.bugs.BugReports
import toolkit.bugs.BugSource
import toolkit.bugs.Feedback
import toolkit.bugs.FeedbackType
import toolkit.bugs.PixelArea
import toolkit.bugs.Vibe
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

    /** From the card's title to its last button. */
    private fun ComposeUiTest.cardHeight(): Float {
        java.awt.EventQueue.invokeAndWait(reporter::start)
        settle()
        waitUntil { reporter.draft != null }
        waitForIdle()
        return onNodeWithText("Save feedback").fetchSemanticsNode().boundsInRoot.bottom - onNodeWithText("Give feedback").fetchSemanticsNode().boundsInRoot.top
    }

    @Test
    fun inATallWindowTheCardEndsUnderWhatItHolds() = runDesktopComposeUiTest(1400, 1600) {
        setContent { BugReportLayer(reporter) }
        val height = cardHeight()
        assertTrue(height in PICTURE_HEIGHT.toFloat()..PICTURE_HEIGHT + 400f, "$height high for a picture of $PICTURE_HEIGHT")
    }

    @Test
    fun inALowWindowTheCardStaysWithinIt() = runDesktopComposeUiTest(1400, 500) {
        setContent { BugReportLayer(reporter) }
        assertTrue(cardHeight() <= 470f)
        val save = onNodeWithText("Save feedback").fetchSemanticsNode().boundsInRoot
        assertTrue(save.bottom < 500f && save.height > 0f, "$save")
    }

    @Test
    fun aWindowThatCannotBeDrawnStillTakesTheWords() = runComposeUiTest {
        val reporter = BugReporter(CoroutineScope(Dispatchers.Swing), capture = { error("the view is gone") }, filer = { store.filer }, source = { BugReports.source })
        setContent { BugReportLayer(reporter) }
        java.awt.EventQueue.invokeAndWait(reporter::start)
        settle()
        waitUntil { reporter.draft != null }
        onNodeWithText("The window's picture could not be taken: the view is gone").assertExists()
        onNodeWithTag(PICTURE_TAG).assertDoesNotExist()
        onNode(hasSetTextAction()).performTextInput("The view went black")
        onNodeWithText("Bug").performClick()
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { settle(); reporter.note != null }
        val note = assertNotNull(reporter.note)
        assertTrue(note.filed, note.text)
        val filed = assertNotNull(store.list().singleOrNull { store.directory(it.id).toString() == note.directory }, note.directory)
        assertEquals("The view went black", filed.description)
        assertEquals("The window's picture could not be taken: the view is gone\n", store.directory(filed.id).resolve("no-picture.txt").toFile().readText())
    }

    @Test
    fun wordsTypedOverChosenOnesAndLeftWithinOneFrameAreKept() = runComposeUiTest {
        setContent { BugReportLayer(reporter) }
        java.awt.EventQueue.invokeAndWait(reporter::start)
        settle()
        waitUntil { reporter.draft != null }
        val field = onNode(hasSetTextAction())
        field.performTextInput("old")
        field.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.A) } }
        waitForIdle()
        val type = assertNotNull(field.fetchSemanticsNode().config[SemanticsActions.SetText].action)
        val leave = assertNotNull(onNodeWithTag(PICTURE_TAG).fetchSemanticsNode().config[SemanticsActions.RequestFocus].action)
        runOnIdle {
            type(AnnotatedString("new"))
            leave()
        }
        waitForIdle()
        assertEquals("new", reporter.draft?.description)
    }

    @Test
    fun enterFilesWhatWasTypedWithTheWholePicture() = runComposeUiTest {
        setContent { BugReportLayer(reporter) }
        java.awt.EventQueue.invokeAndWait(reporter::start)
        settle()
        waitUntil { reporter.draft != null }
        onNode(hasSetTextAction()).performTextInput("The menu draws behind the view")
        onNodeWithText("Bug").performClick()
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { settle(); reporter.note != null }
        val note = assertNotNull(reporter.note)
        assertTrue(note.filed, note.text)
        val filed = assertNotNull(store.list().singleOrNull { store.directory(it.id).toString() == note.directory }, note.directory)
        assertNull(reporter.draft)
        assertEquals("The menu draws behind the view", filed.description)
        assertEquals("editor", filed.app)
        assertEquals(Feedback(FeedbackType.BUG), filed.feedback)
        assertEquals("/projects/witchy", filed.project)
        assertEquals(PixelArea(0, 0, PICTURE_WIDTH, PICTURE_HEIGHT), filed.crop)
        assertTrue(store.directory(filed.id).resolve(BugReports.SCREENSHOT).exists())
        assertTrue(note.text.contains(note.directory!!), note.text)
        onNodeWithText("Feedback saved in ${note.directory}").assertExists()
    }

    @Test
    fun saveReportAndSubmitReportButtonsBothWork() = runComposeUiTest {
        var submittedDesc: String? = null
        var submittedApp: String? = null
        var submittedTo: String? = null
        var submittedFeedback: Feedback? = null
        BugReports.source = BugSource("editor", "abc1234", "the sample editor", reportsTo = "sample")
        val submitReporter = BugReporter(
            CoroutineScope(Dispatchers.Swing),
            capture = { picture() },
            filer = { store.filer },
            source = { BugReports.source },
            submitter = {
                toolkit.bugs.BugSubmitter { description, source, _, _, _, _, _, _, feedback ->
                    submittedFeedback = feedback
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
        onNodeWithText("Save feedback").assertExists()
        onNodeWithText("Submit feedback").assertExists()
        onNode(hasSetTextAction()).performTextInput("Submit me to dittoSPACE")
        onNodeWithText("Submit feedback").performClick()
        waitForIdle()
        assertNotNull(submitReporter.draft, "nothing is sent before a type is chosen")
        onNodeWithText("Choose a type first").assertExists()
        // The keyboard is on the types now, one stop for Tab: Right chooses the first, then the next.
        onNodeWithText("Bug").assertIsFocused()
        onNodeWithText("Bug").performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        onNodeWithText("Bug").performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        assertEquals(FeedbackType.FEATURE, submitReporter.draft?.type)
        onNodeWithText("What would you like to tell us?").assertDoesNotExist()
        onNodeWithContentDescription("Happy").performClick()
        onNodeWithText("Submit feedback").performClick()
        waitUntil(timeoutMillis = 5_000) { settle(); submitReporter.note?.text == "Your feedback is open in the browser" }
        assertEquals("Submit me to dittoSPACE", submittedDesc)
        assertEquals("editor", submittedApp)
        assertEquals(Feedback(FeedbackType.FEATURE, Vibe.FACES[3]), submittedFeedback)
        assertEquals("sample", submittedTo, "the project the program names")
        assertEquals(emptyList(), store.list(), "Submit does not write a local copy")
    }

    @Test
    fun filesAttachedAreListedAndSavedOrSubmittedWithTheReport() = runComposeUiTest {
        BugReports.source = BugSource("editor", "abc1234", attachments = { mapOf("editor.log" to "log".encodeToByteArray()) })
        var submitted: Set<String>? = null
        var own: List<String>? = null
        var answer = toolkit.bugs.SubmittedFeedback("https://x")
        val submitter = object : toolkit.bugs.BugSubmitter {
            override fun submit(
                description: String, source: BugSource, window: PixelArea, crop: PixelArea, full: ByteArray, screenshot: ByteArray,
                original: ByteArray?, marks: List<toolkit.bugs.BugMark>, feedback: Feedback,
            ) = error("the files go with it")

            override fun submit(
                description: String, source: BugSource, window: PixelArea, crop: PixelArea, full: ByteArray, screenshot: ByteArray,
                original: ByteArray?, marks: List<toolkit.bugs.BugMark>, feedback: Feedback, files: List<toolkit.bugs.FeedbackFile>,
            ) = answer.also {
                own = files.map { "${it.name} ${it.size} ${it.read().decodeToString()}" }
                // Last, as it is what is waited for, on another thread.
                submitted = source.attachments().keys
            }
        }
        val both = BugReporter(
            CoroutineScope(Dispatchers.Swing), capture = { picture() }, filer = { store.filer }, source = { BugReports.source },
            submitter = { submitter },
        )
        var picked = listOf("notes.txt", "notes.txt", "screenshot.png").map { BugFile(it, 1200) { it.encodeToByteArray() } }
        setContent { androidx.compose.runtime.CompositionLocalProvider(LocalFilesToAttach provides { picked }) { BugReportLayer(both) } }
        fun written() {
            java.awt.EventQueue.invokeAndWait(both::start)
            settle()
            waitUntil { both.draft != null }
            onNodeWithText("Attach files").performClick()
            waitUntil { settle(); both.draft!!.files.size == 4 }
            onNode(hasSetTextAction()).performTextInput("See the notes")
            onNodeWithText("Bug").performClick()
        }
        written()
        for (name in listOf("editor.log", "notes.txt", "notes 2.txt", "screenshot 2.png")) onNodeWithText(name).assertExists()
        onNodeWithContentDescription("Remove notes 2.txt").performClick()
        onNodeWithText("Save feedback").performClick()
        waitUntil(timeoutMillis = 5_000) { settle(); both.note != null }
        val directory = store.directory(store.list().single().id)
        assertTrue(directory.resolve("notes.txt").exists() && directory.resolve("screenshot 2.png").exists() && directory.resolve("editor.log").exists())
        assertTrue(!directory.resolve("notes 2.txt").exists(), "one taken off stays out")

        written()
        onNodeWithText("Submit feedback").performClick()
        waitUntil(timeoutMillis = 5_000) { settle(); submitted != null }
        assertEquals(setOf("editor.log"), submitted)
        assertEquals(listOf("notes.txt 1200 notes.txt", "notes 2.txt 1200 notes.txt", "screenshot 2.png 1200 screenshot.png"), own)
        waitUntil(timeoutMillis = 5_000) { settle(); both.note?.text == "Your feedback is open in the browser" }

        answer = toolkit.bugs.SubmittedFeedback(
            "https://x", listOf(toolkit.bugs.UnsentFile("notes.txt", toolkit.bugs.FeedbackLimit.FILE), toolkit.bugs.UnsentFile("notes 2.txt", null, "it can't be read")),
            toolkit.bugs.FeedbackLimits(1024 * 1024, 5, 10),
        )
        written()
        onNodeWithText("Submit feedback").performClick()
        waitUntil(timeoutMillis = 5_000) { settle(); both.note?.text == "Your feedback is open in the browser, but not every file was sent" }
        onNodeWithText("notes.txt: over 1 MB, the most for one file\nnotes 2.txt: it can't be read").assertExists()
        mainClock.advanceTimeBy(60_000)
        assertNotNull(both.note, "said until it is closed: the browser stands in front")

        // The server's limit is known now, so a file over it is marked as it is attached.
        picked = listOf(BugFile("film.mp4", 2_000_000) { ByteArray(0) }, BugFile("a", 1) { ByteArray(0) }, BugFile("b", 1) { ByteArray(0) })
        written()
        onNodeWithText("Too big to send").assertExists()
    }

    @Test
    fun theOpenDocumentGoesOnlyWhereItIsTicked() = runComposeUiTest {
        var content = "as F12 went down"
        var fails = false
        var document: toolkit.bugs.FeedbackDocument? = toolkit.bugs.FeedbackDocument {
            val now = content
            { if (fails) error("it can't be read") else mapOf("notes.txt" to now.encodeToByteArray()) }
        }
        BugReports.source = BugSource("editor", "abc1234", document = { document })
        var sent: List<String>? = null
        var dropped = 0
        val submitter = object : toolkit.bugs.BugSubmitter {
            override fun dropped() {
                dropped++
            }

            override fun submit(
                description: String, source: BugSource, window: PixelArea, crop: PixelArea, full: ByteArray, screenshot: ByteArray,
                original: ByteArray?, marks: List<toolkit.bugs.BugMark>, feedback: Feedback,
            ) = error("the files go with it")

            override fun submit(
                description: String, source: BugSource, window: PixelArea, crop: PixelArea, full: ByteArray, screenshot: ByteArray,
                original: ByteArray?, marks: List<toolkit.bugs.BugMark>, feedback: Feedback, files: List<toolkit.bugs.FeedbackFile>,
            ) = toolkit.bugs.SubmittedFeedback("https://x").also { sent = files.map { "${it.name} ${it.size} ${it.read().decodeToString()}" } }
        }
        val both = BugReporter(
            CoroutineScope(Dispatchers.Swing), capture = { picture() }, filer = { store.filer }, source = { BugReports.source }, submitter = { submitter },
        )
        val picked = listOf(BugFile("notes.txt", 4) { "mine".encodeToByteArray() })
        setContent { androidx.compose.runtime.CompositionLocalProvider(LocalFilesToAttach provides { picked }) { BugReportLayer(both) } }
        fun written() {
            java.awt.EventQueue.invokeAndWait(both::start)
            settle()
            waitUntil { both.draft != null }
            onNode(hasSetTextAction()).performTextInput("See the notes")
            onNodeWithText("Bug").performClick()
        }
        fun sent(press: String) {
            onNodeWithText(press).performClick()
            waitUntil(timeoutMillis = 5_000) { settle(); both.note?.busy == false }
        }
        written()
        onNodeWithText("Attach the document").assertExists()
        sent("Submit feedback")
        assertEquals(emptyList(), sent, "it stays here unless ticked")

        both.note = null
        written()
        onNodeWithText("Attach files").performClick()
        waitUntil { settle(); both.draft!!.files.size == 1 }
        onNodeWithText("Attach the document").performClick()
        content = "as it was sent"
        sent("Submit feedback")
        assertEquals(listOf("notes.txt 4 mine", "notes 2.txt 14 as it was sent"), sent)

        both.note = null
        written()
        onNodeWithText("Attach the document").performClick()
        sent("Save feedback")
        assertEquals("as it was sent", Files.readString(store.directory(store.list().single().id).resolve("notes.txt")))

        both.note = null
        fails = true
        written()
        onNodeWithText("Attach the document").performClick()
        sent("Submit feedback")
        assertEquals("The feedback could not be submitted: it can't be read", both.note?.text)
        assertEquals(1, dropped, "the tab opened for it is told that nothing comes")
        assertEquals("See the notes", both.draft?.description, "the card is back")
        java.awt.EventQueue.invokeAndWait(both::cancel)

        document = null
        written()
        onNodeWithText("Attach the document").assertDoesNotExist()
    }

    @Test
    fun whatCouldNotBeSubmittedIsBackWithAllThatWasWritten() = runComposeUiTest {
        BugReports.source = BugSource("editor", "abc1234")
        var tries = 0
        val refused = BugReporter(
            CoroutineScope(Dispatchers.Swing), capture = { picture() }, filer = { store.filer }, source = { BugReports.source },
            submitter = { toolkit.bugs.BugSubmitter { _, _, _, _, _, _, _, _, _ -> if (tries++ < 2) error("One report every 30 seconds. Try again in 12 s.") else "https://x" } },
        )
        val picked = listOf(BugFile("notes.txt", 5) { "notes".encodeToByteArray() })
        setContent { androidx.compose.runtime.CompositionLocalProvider(LocalFilesToAttach provides { picked }) { BugReportLayer(refused) } }
        java.awt.EventQueue.invokeAndWait(refused::start)
        settle()
        waitUntil { refused.draft != null }
        val draft = refused.draft!!
        onNodeWithText("Attach files").performClick()
        waitUntil { settle(); draft.files.size == 1 }
        onNode(hasSetTextAction()).performTextInput("Long and thought out")
        onNodeWithText("Bug").performClick()
        repeat(2) {
            onNodeWithText("Submit feedback").performClick()
            waitUntil(timeoutMillis = 5_000) { settle(); tries == it + 1 && refused.draft === draft }
            waitForIdle()
            val why = androidx.compose.ui.test.hasText("The feedback could not be submitted: One report every 30 seconds. Try again in 12 s.")
            onAllNodes(androidx.compose.ui.test.isRoot())[onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().lastIndex]
                .assert(androidx.compose.ui.test.hasAnyDescendant(why), { "why stands over the card" })
            onNode(hasSetTextAction()).assertTextEquals("Long and thought out")
            onNodeWithText("notes.txt").assertExists()
        }
        assertEquals(FeedbackType.BUG, draft.type)
        assertTrue(!draft.picture.isClosed)
        onNodeWithText("Submit feedback").performClick()
        waitUntil(timeoutMillis = 5_000) { settle(); refused.note?.filed == true && refused.note?.busy == false }
        waitForIdle()
        assertNull(refused.draft)
        assertTrue(draft.picture.isClosed, "let go of once it is sent")
    }

    /** The note stands where the window's notices do, and below one that stands there already, for as long as it does. */
    @Test
    fun theNoteStandsClearOfTheWindowsNotice() = runComposeUiTest {
        val place = 48.dp
        var notice by androidx.compose.runtime.mutableStateOf<androidx.compose.ui.unit.Dp?>(null)
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalPopupPlaces provides androidx.compose.runtime.remember { PopupPlaces() }) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                    notice?.let { top -> NoticePlace(top) { com.isycat.compose.ditto.NoticeBar("Main had changes not saved") } }
                }
                BugReportLayer(reporter)
            }
        }
        fun top(text: String) = onNodeWithText(text).fetchSemanticsNode().let { it.positionInWindow.y + it.size.height / 2 }
        reporter.note = BugNote(true, "Feedback saved", busy = true)
        waitForIdle()
        val alone = top("Feedback saved")
        notice = place
        waitForIdle()
        assertEquals(alone, top("Main had changes not saved"), 2f, "the notice keeps its place")
        assertTrue(top("Feedback saved") >= alone + 50f, "the note stands below it, at ${top("Feedback saved")} rather than $alone")
        notice = 300.dp
        waitForIdle()
        assertEquals(alone, top("Feedback saved"), "a notice elsewhere moves nothing")
        notice = null
        waitForIdle()
        assertEquals(alone, top("Feedback saved"))
    }

    @Test
    fun aReportThatFailedWaitsForTheOneBeingWritten() = runComposeUiTest {
        BugReports.source = BugSource("editor", "abc1234")
        val answer = java.util.concurrent.CountDownLatch(1)
        val slow = BugReporter(
            CoroutineScope(Dispatchers.Swing), capture = { picture() }, filer = { store.filer }, source = { BugReports.source },
            submitter = { toolkit.bugs.BugSubmitter { _, _, _, _, _, _, _, _, _ -> answer.await(); error("no answer") } },
        )
        setContent { BugReportLayer(slow) }
        fun opened(): BugDraft {
            java.awt.EventQueue.invokeAndWait(slow::start)
            settle()
            waitUntil { slow.draft != null }
            return slow.draft!!
        }
        val first = opened()
        onNode(hasSetTextAction()).performTextInput("First")
        onNodeWithText("Bug").performClick()
        onNodeWithText("Submit feedback").performClick()
        waitForIdle()
        val second = opened()
        answer.countDown()
        waitUntil(timeoutMillis = 5_000) { settle(); slow.note?.filed == false }
        assertTrue(slow.draft === second)
        onNodeWithText("Cancel").performClick()
        waitForIdle()
        assertTrue(slow.draft === first && second.picture.isClosed)
        onNode(hasSetTextAction()).assertTextEquals("First")
        java.awt.EventQueue.invokeAndWait(slow::close)
        waitForIdle()
        assertTrue(slow.draft == null && first.picture.isClosed)
    }

    @Test
    fun oneVibeAtMostIsChosenAndASecondPressTakesItBack() = runComposeUiTest {
        setContent { BugReportLayer(reporter) }
        java.awt.EventQueue.invokeAndWait(reporter::start)
        settle()
        waitUntil { reporter.draft != null }
        val draft = reporter.draft!!
        assertNull(draft.type)
        assertNull(draft.vibe)
        onNodeWithContentDescription("Confused").performClick()
        assertEquals(Vibe.CONFUSED, draft.vibe)
        onNodeWithContentDescription("Very happy").performClick()
        assertEquals("very_happy", draft.vibe?.id)
        onNodeWithContentDescription("Very happy").performClick()
        assertNull(draft.vibe)
        if (Emoji.font == null) return@runComposeUiTest
        onNodeWithContentDescription("Another emoji").performClick()
        onNodeWithContentDescription("🚀").requestFocus().performKeyInput { pressKey(Key.Escape) }
        onNodeWithContentDescription("🚀").assertDoesNotExist()
        assertNotNull(reporter.draft, "Escape closes the list alone")
        onNodeWithContentDescription("Another emoji").performClick()
        onNodeWithContentDescription("🚀").performClick()
        assertEquals("🚀", draft.vibe?.id)
        onNodeWithContentDescription("🚀").assertDoesNotExist()
        onNodeWithContentDescription("Another emoji").performClick()
        assertNull(draft.vibe)
    }

    @Test
    fun tabLeavesTheWordsForTheChoices() = runComposeUiTest {
        setContent { BugReportLayer(reporter) }
        java.awt.EventQueue.invokeAndWait(reporter::start)
        settle()
        waitUntil { reporter.draft != null }
        val field = onNode(hasSetTextAction())
        field.performTextInput("words")
        field.performKeyInput { pressKey(Key.Tab) }
        waitForIdle()
        field.assertIsNotFocused()
        assertEquals("words", reporter.draft?.description)
    }

    @Test
    fun everyEmojiOfferedIsOneThatTheSystemDraws() {
        val offered = Vibe.FACES.map { it.emoji } + Vibe.CONFUSED.emoji + Emoji.OFFERED
        assertEquals(offered.size, offered.toSet().size, "one is offered twice")
        val font = Emoji.typeface ?: return
        for (emoji in offered) assertTrue(font.getUTF32Glyph(emoji.codePointAt(0)) != 0.toShort(), "$emoji is not in ${font.familyName}")
    }

    /** Windows and macOS always have a font of coloured emoji; a Linux may have none, where the faces read as their names. */
    @Test
    fun theFacesAreDrawnInColour() = runComposeUiTest {
        val linux = System.getProperty("os.name").startsWith("Linux")
        assertTrue(linux || Emoji.font != null, "no font of emoji was found")
        if (Emoji.font == null) return@runComposeUiTest
        setContent { BugReportLayer(reporter) }
        java.awt.EventQueue.invokeAndWait(reporter::start)
        settle()
        waitUntil { reporter.draft != null }
        waitForIdle()
        for (vibe in Vibe.FACES + Vibe.CONFUSED) {
            val drawn = onNodeWithContentDescription(vibe.label).captureToImage().toPixelMap()
            var yellow = 0
            for (y in 0 until drawn.height) for (x in 0 until drawn.width) drawn[x, y].let { if (it.red > 0.8f && it.green > 0.5f && it.blue < 0.5f) yellow++ }
            assertTrue(yellow > 60, "${vibe.label} has $yellow yellow pixels")
        }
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
