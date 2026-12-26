package toolkit.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import toolkit.bugs.BugReports
import toolkit.bugs.BugSource
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The bug report's markup as a person uses it, headless: tools chosen by key and by the bar, marks drawn, picked, moved
 * and deleted, undone and redone, text typed, and the report filed with the marks drawn in and the original kept.
 */
@OptIn(ExperimentalTestApi::class)
class MarkupUiTest {
    private val root = Files.createTempDirectory("bug-reports")
    private val store = BugReports(root)
    private val reporter = BugReporter(CoroutineScope(Dispatchers.Swing), capture = { picture() }, filer = { store.filer }, source = { BugReports.source })

    init {
        BugReports.source = BugSource("editor", "abc1234", "the sample editor") { "/projects/witchy" }
    }

    @AfterTest
    fun forget() {
        BugReports.source = null
    }

    /** A picture with something to point at: bands of colour and a light panel. */
    private fun picture() = org.jetbrains.skia.Bitmap().apply {
        allocPixels(org.jetbrains.skia.ImageInfo.makeN32Premul(WIDTH, HEIGHT))
        erase(0xFF1E2230.toInt())
        erase(0xFF2B3B5E.toInt(), org.jetbrains.skia.IRect.makeLTRB(0, 0, WIDTH, 40))
        erase(0xFFDDE3EE.toInt(), org.jetbrains.skia.IRect.makeLTRB(380, 120, 600, 300))
        erase(0xFF5B8DEF.toInt(), org.jetbrains.skia.IRect.makeLTRB(60, 140, 300, 180))
        setImmutable()
    }

    private fun settle() = java.awt.EventQueue.invokeAndWait {}

    private fun ComposeUiTest.open(): BugDraft {
        setContent { BugReportLayer(reporter) }
        java.awt.EventQueue.invokeAndWait(reporter::start)
        settle()
        waitUntil { reporter.draft != null }
        return reporter.draft!!
    }

    /** A drag across the picture from [from] to [to], parts of its size from its top left. */
    private fun ComposeUiTest.drag(from: Offset, to: Offset) {
        onNodeWithTag(PICTURE_TAG).performMouseInput {
            val a = Offset(width * from.x, height * from.y)
            val b = Offset(width * to.x, height * to.y)
            moveTo(a)
            press()
            for (i in 1..8) moveTo(a + (b - a) * (i / 8f))
            release()
        }
        waitForIdle()
    }

    private fun ComposeUiTest.key(key: Key) = onNodeWithTag(PICTURE_TAG).performKeyInput { pressKey(key) }

    @Test
    fun keysChooseToolsAndADragDrawsEachKindOfMark() = runComposeUiTest {
        val draft = open()
        // A click on the picture takes the keyboard from the description, so letters choose tools.
        onNodeWithTag(PICTURE_TAG).performMouseInput { click(center) }
        waitForIdle()
        val tools = listOf(
            Key.E to MarkKind.ELLIPSE, Key.R to MarkKind.RECTANGLE, Key.A to MarkKind.ARROW, Key.P to MarkKind.PEN,
            Key.H to MarkKind.HIGHLIGHTER, Key.B to MarkKind.PIXELATE, Key.X to MarkKind.REDACT,
        )
        for ((i, pair) in tools.withIndex()) {
            val (key, kind) = pair
            key(key)
            waitForIdle()
            assertEquals(kind, reporter.style.tool.kind)
            val y = 0.08f + i * 0.12f
            drag(Offset(0.1f, y), Offset(0.4f, y + 0.08f))
        }
        assertEquals(tools.map { it.second }, draft.markup.marks.map { it.kind })
        assertEquals("Undo add redact", draft.markup.undo.undoLabel)
        // Undo and redo by their keys.
        onNodeWithTag(PICTURE_TAG).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
        waitForIdle()
        assertEquals(tools.size - 1, draft.markup.marks.size)
        onNodeWithTag(PICTURE_TAG).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Y) } }
        waitForIdle()
        assertEquals(tools.size, draft.markup.marks.size)
    }

    @Test
    fun aMarkIsPickedMovedRecolouredAndDeleted() = runComposeUiTest {
        val draft = open()
        onNodeWithTag(PICTURE_TAG).performMouseInput { click(center) }
        key(Key.R)
        drag(Offset(0.2f, 0.2f), Offset(0.4f, 0.5f))
        val drawn = assertIs<BoxMark>(draft.markup.marks.single())
        assertNull(draft.markup.selected, "a mark just drawn is not selected until actively picked")
        // With select, a drag on its edge moves it.
        key(Key.V)
        drag(Offset(0.2f, 0.35f), Offset(0.3f, 0.45f))
        val moved = assertIs<BoxMark>(draft.markup.marks.single())
        assertTrue(moved.area.left > drawn.area.left + 30 && moved.area.top > drawn.area.top + 20, "moved from ${drawn.area} to ${moved.area}")
        // A colour chosen with it picked recolours it.
        onNode(hasContentDescription("Colour ${hex(MARK_COLOURS[4])}")).performClick()
        waitForIdle()
        assertEquals(MARK_COLOURS[4], draft.markup.marks.single().colour)
        // Delete deletes it; undo brings it back.
        key(Key.Delete)
        waitForIdle()
        assertEquals(emptyList(), draft.markup.marks)
        onNode(hasContentDescription("Undo delete rectangle (${MarkupKeys.Defaults.label(MarkupCommand.UNDO)})")).performClick()
        waitForIdle()
        assertEquals(1, draft.markup.marks.size)
    }

    @Test
    fun textIsTypedWhereClickedAndEnterEndsItWithoutFiling() = runComposeUiTest {
        val draft = open()
        onNodeWithTag(PICTURE_TAG).performMouseInput { click(center) }
        key(Key.T)
        onNodeWithTag(PICTURE_TAG).performMouseInput { click(Offset(width * 0.6f, height * 0.2f)) }
        waitForIdle()
        onNodeWithTag(TEXT_MARK_TAG).performTextInput("this panel")
        onNodeWithTag(TEXT_MARK_TAG).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertNotNull(reporter.draft, "Enter in a text mark ends it, and files nothing")
        val text = assertIs<TextMark>(draft.markup.marks.single())
        assertEquals("this panel", text.text)
        assertNull(draft.markup.editing)
        assertTrue(text.size.width > text.width * 3, "laid out: ${text.size}")
    }

    @Test
    fun textTypedOverChosenTextAndLeftWithinOneFrameIsKept() = runComposeUiTest {
        val draft = open()
        onNodeWithTag(PICTURE_TAG).performMouseInput { click(center) }
        key(Key.T)
        onNodeWithTag(PICTURE_TAG).performMouseInput { click(Offset(width * 0.6f, height * 0.2f)) }
        waitForIdle()
        val field = onNodeWithTag(TEXT_MARK_TAG)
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
        assertEquals("new", assertIs<TextMark>(draft.markup.marks.single()).text)
    }

    @Test
    fun aFiledReportHasItsMarksDrawnInAndKeepsTheOriginal() = runComposeUiTest {
        val draft = open()
        onNodeWithTag(PICTURE_TAG).performMouseInput { click(center) }
        key(Key.E)
        drag(Offset(0.55f, 0.3f), Offset(0.98f, 0.85f))
        key(Key.A)
        drag(Offset(0.2f, 0.85f), Offset(0.55f, 0.6f))
        key(Key.T)
        onNodeWithTag(PICTURE_TAG).performMouseInput { click(Offset(width * 0.05f, height * 0.92f)) }
        waitForIdle()
        onNodeWithTag(TEXT_MARK_TAG).performTextInput("the panel draws over the list")
        onNodeWithTag(TEXT_MARK_TAG).performKeyInput { pressKey(Key.Enter) }
        key(Key.B)
        drag(Offset(0.1f, 0.33f), Offset(0.47f, 0.52f))
        waitForIdle()
        pictures?.let { directory -> save(directory.resolve("bug-report-markup.png")) }
        onNode(hasSetTextAction() and !hasTestTagOf(TEXT_MARK_TAG)).performTextInput("The light panel covers the list")
        onNodeWithText("Bug").performClick()
        onNode(hasSetTextAction() and !hasTestTagOf(TEXT_MARK_TAG)).performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { settle(); reporter.note != null }
        val note = assertNotNull(reporter.note)
        assertTrue(note.filed, note.text)
        val filed = assertNotNull(store.list().singleOrNull { store.directory(it.id).toString() == note.directory }, note.directory)
        assertEquals(listOf("ellipse", "arrow", "text", "pixelate"), filed.marks.map { it.kind })
        assertEquals("the panel draws over the list", filed.marks[2].text)
        val directory = store.directory(filed.id)
        assertTrue(directory.resolve(BugReports.ORIGINAL).exists())
        val original = org.jetbrains.skia.Image.makeFromEncoded(directory.resolve(BugReports.ORIGINAL).readBytes())
        val full = org.jetbrains.skia.Image.makeFromEncoded(directory.resolve(BugReports.FULL).readBytes())
        assertEquals(WIDTH, full.width)
        // The original is the picture as taken; the full picture has the ellipse drawn on the panel's left edge.
        val edge = filed.marks[0].area
        val y = edge.y + edge.height / 2
        val x = edge.x + 3
        assertEquals(0xFF1E2230.toInt(), pixel(original, x, y))
        assertEquals(MARK_COLOURS[0].toArgb(), pixel(full, x, y), "the ellipse's red, at $x,$y")
        // What was pixelated stays pixelated in the original: the band's top edge is averaged with what is above it.
        val hidden = filed.marks[3].area
        assertTrue(hidden.y < 140 && hidden.y + hidden.height > 140, "pixelated $hidden")
        val (hx, hy) = 150 to 140
        assertEquals(pixel(full, hx, hy), pixel(original, hx, hy))
        assertTrue(pixel(original, hx, hy) != 0xFF5B8DEF.toInt(), "the band's edge is no longer sharp in the original")
        pictures?.let { out -> Files.write(out.resolve("bug-report-filed.png"), directory.resolve(BugReports.SCREENSHOT).readBytes()) }
    }

    private fun pixel(image: org.jetbrains.skia.Image, x: Int, y: Int): Int {
        val bitmap = org.jetbrains.skia.Bitmap()
        bitmap.allocPixels(org.jetbrains.skia.ImageInfo.makeN32Premul(image.width, image.height))
        image.readPixels(bitmap)
        return bitmap.getColor(x, y)
    }

    private fun hasTestTagOf(tag: String) = androidx.compose.ui.test.hasTestTag(tag)

    /** Where the pictures this test makes are kept for a person to look at, given as `-Ptoolkit.markup.pictures=<dir>`. */
    private val pictures = System.getProperty("toolkit.markup.pictures")?.let { java.nio.file.Path.of(it).also(Files::createDirectories) }

    /** The card as drawn, the topmost of the window's layers. */
    private fun ComposeUiTest.save(file: java.nio.file.Path) {
        val image = onAllNodes(isRoot()).fetchSemanticsNodes().indices.last().let { onAllNodes(isRoot())[it] }.captureToImage()
        val skia = org.jetbrains.skia.Image.makeFromBitmap(image.asSkiaBitmap())
        Files.write(file, skia.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
    }

    private companion object {
        const val WIDTH = 640
        const val HEIGHT = 360
    }
}
