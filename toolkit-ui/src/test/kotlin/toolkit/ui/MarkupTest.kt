package toolkit.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntRect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The bug report's marks: what a click picks, how a drag moves and resizes them, and one undo step for each change. */
class MarkupTest {
    private val red = MARK_COLOURS[0]

    @Test
    fun anOutlineIsPickedOnItsLineAndAFilledAreaAnywhereInside() {
        val ellipse = BoxMark(1, MarkKind.ELLIPSE, Offset(100f, 100f), Offset(300f, 200f), red, 4f)
        assertTrue(ellipse.hit(Offset(100f, 150f), 2f), "the left of the ellipse")
        assertTrue(ellipse.hit(Offset(200f, 101f), 2f), "the top of the ellipse")
        assertFalse(ellipse.hit(Offset(200f, 150f), 2f), "the middle of an outline is not on it")
        assertFalse(ellipse.hit(Offset(105f, 105f), 2f), "the box's corner is outside the ellipse")
        val rectangle = BoxMark(2, MarkKind.RECTANGLE, Offset(10f, 10f), Offset(60f, 40f), red, 4f)
        assertTrue(rectangle.hit(Offset(60f, 25f), 1f))
        assertFalse(rectangle.hit(Offset(35f, 25f), 1f))
        val redact = BoxMark(3, MarkKind.REDACT, Offset(10f, 10f), Offset(60f, 40f), red, 4f)
        assertTrue(redact.hit(Offset(35f, 25f), 1f))
        val arrow = ArrowMark(4, Offset(0f, 0f), Offset(100f, 0f), red, 4f)
        assertTrue(arrow.hit(Offset(50f, 3f), 1f))
        assertFalse(arrow.hit(Offset(50f, 30f), 1f))
        val pen = LineMark(5, MarkKind.PEN, listOf(Offset(0f, 0f), Offset(50f, 50f), Offset(100f, 0f)), red, 4f)
        assertTrue(pen.hit(Offset(75f, 25f), 2f))
        assertFalse(pen.hit(Offset(50f, 0f), 2f))
    }

    @Test
    fun aBoxResizesFromTheCornerOppositeTheOneHeldAndShiftSquaresIt() {
        val box = BoxMark(1, MarkKind.RECTANGLE, Offset(10f, 10f), Offset(50f, 30f), red, 2f)
        val bottomRight = box.handles.indexOf(Offset(50f, 30f))
        val resized = box.reshaped(bottomRight, Offset(80f, 70f), square = false) as BoxMark
        assertEquals(Rect(10f, 10f, 80f, 70f), resized.area)
        val squared = box.reshaped(bottomRight, Offset(80f, 50f), square = true) as BoxMark
        assertEquals(Rect(10f, 10f, 80f, 80f), squared.area, "Shift keeps a box square, its side the longer drag")
        // Dragged past the fixed corner, the box turns over rather than going inside out.
        val over = box.reshaped(bottomRight, Offset(0f, 0f), square = false) as BoxMark
        assertEquals(Rect(0f, 0f, 10f, 10f), over.area)
    }

    @Test
    fun anArrowsEndMovesAloneAndShiftKeepsItAt45DegreeSteps() {
        val arrow = ArrowMark(1, Offset(0f, 0f), Offset(100f, 0f), red, 4f)
        val head = arrow.reshaped(1, Offset(100f, 90f), square = true) as ArrowMark
        assertEquals(Offset(0f, 0f), head.from)
        assertEquals(head.to.x, head.to.y, 0.01f, "snapped to 45°: ${head.to}")
        val tail = arrow.reshaped(0, Offset(20f, 5f), square = false) as ArrowMark
        assertEquals(Offset(20f, 5f), tail.from)
        assertEquals(Offset(100f, 0f), tail.to)
    }

    @Test
    fun everyChangeIsOneNamedUndoStepAndADragIsOne() {
        val markup = Markup(640, 360)
        val ellipse = BoxMark(markup.id(), MarkKind.ELLIPSE, Offset(10f, 10f), Offset(90f, 60f), red, 4f)
        markup.add(ellipse)
        assertEquals("Undo add ellipse", markup.undo.undoLabel)
        // A drag shows every step and undoes as one.
        markup.begin()
        for (dx in 1..20) markup.live(markup.state.copy(marks = listOf(ellipse.moved(Offset(dx.toFloat(), 0f)))))
        markup.commit("Move ellipse")
        assertEquals(Offset(30f, 10f), (markup.marks.single() as BoxMark).a)
        markup.selected = ellipse.id
        markup.replace("Recolour ellipse", markup.marks.single().recoloured(Color.White))
        markup.cropTo(IntRect(0, 0, 320, 180))
        markup.delete(ellipse.id)
        assertNull(markup.selected, "a deleted mark is no longer picked")
        assertEquals(listOf("Add ellipse", "Move ellipse", "Recolour ellipse", "Crop", "Delete ellipse"), markup.undo.history.map { it.name })
        markup.undo()
        markup.undo()
        assertEquals(null, markup.crop)
        assertEquals(Color.White, markup.marks.single().colour)
        markup.undo()
        markup.undo()
        assertEquals(Offset(10f, 10f), (markup.marks.single() as BoxMark).a)
        markup.redo()
        assertEquals(Offset(30f, 10f), (markup.marks.single() as BoxMark).a)
        // A drag that changed nothing leaves no step.
        markup.begin()
        markup.commit("Move ellipse")
        assertEquals(2, markup.undo.history.size)
    }

    @Test
    fun textTypedIsOneStepAndTextLeftEmptyLeavesNothing() {
        val markup = Markup(640, 360)
        val empty = TextMark(markup.id(), Offset(20f, 20f), "", red, 20f)
        markup.startText(empty, new = true)
        markup.finishText()
        assertEquals(emptyList(), markup.marks)
        assertFalse(markup.undo.canUndo, "an empty text never typed in leaves nothing to undo")
        val text = TextMark(markup.id(), Offset(20f, 20f), "", red, 20f)
        markup.startText(text, new = true)
        for (typed in listOf("t", "th", "this")) markup.live(markup.state.copy(marks = listOf(text.copy(text = typed))))
        markup.finishText()
        assertEquals(listOf("Add text"), markup.undo.history.map { it.name })
        assertEquals("this", (markup.marks.single() as TextMark).text)
        // Typing again into it, and emptying it, deletes it as one step.
        markup.startText(markup.marks.single() as TextMark, new = false)
        markup.live(markup.state.copy(marks = listOf(text.copy(text = ""))))
        markup.finishText()
        assertEquals(emptyList(), markup.marks)
        markup.undo()
        assertEquals("this", (markup.marks.single() as TextMark).text)
    }

    @Test
    fun theTopMarkUnderThePointerIsPicked() {
        val markup = Markup(640, 360)
        val under = BoxMark(markup.id(), MarkKind.REDACT, Offset(0f, 0f), Offset(100f, 100f), red, 4f)
        val over = BoxMark(markup.id(), MarkKind.PIXELATE, Offset(50f, 50f), Offset(150f, 150f), red, 4f)
        markup.add(under)
        markup.add(over)
        assertEquals(over.id, markup.markAt(Offset(75f, 75f), 2f)?.id)
        assertEquals(under.id, markup.markAt(Offset(25f, 25f), 2f)?.id)
        assertNull(markup.markAt(Offset(300f, 300f), 2f))
    }

    @Test
    fun pixelatingAveragesEachSquare() {
        val picture = org.jetbrains.skia.Bitmap().apply {
            allocPixels(org.jetbrains.skia.ImageInfo.makeN32Premul(4, 2))
            erase(0xFF000000.toInt())
            erase(0xFFFFFFFF.toInt(), org.jetbrains.skia.IRect.makeLTRB(0, 0, 1, 2))
            setImmutable()
        }
        val small = averaged(picture, 2)
        assertEquals(2, small.width)
        assertEquals(1, small.height)
        // Half white, half black: grey (128, rounded); the other square black.
        assertEquals(0xFF808080.toInt(), small.getColor(0, 0))
        assertEquals(0xFF000000.toInt(), small.getColor(1, 0))
    }
}
