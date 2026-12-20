package toolkit.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntRect
import toolkit.text.SourceText
import toolkit.text.loc
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The marks drawn on a bug report's picture, and the part of it kept: what the card's markup edits, in the picture's
 * own pixels. Marks stay editable (picked, moved, resized, recoloured, deleted) until the report is filed, when they are
 * drawn into its pictures ([MarkupDrawing.flatten]). Every change is one named step of its own [undo] history, the crop
 * included; the pick ([selected]) is apart from it.
 */
class Markup(val width: Int, val height: Int) {
    /** The marks, bottom first, and the part of the picture kept (all of it where null). */
    var state: MarkupState by mutableStateOf(MarkupState(emptyList(), null))
        private set

    val marks: List<Mark> get() = state.marks
    val crop: IntRect? get() = state.crop

    /** The mark picked, by id, or null. */
    var selected: Int? by mutableStateOf(null)

    /** The text mark being typed into, by id, or null. */
    var editing: Int? by mutableStateOf(null)

    val undo = UndoStack()

    /** Bumped at every change of [undo], so its labels and buttons are read again. */
    var revision by mutableIntStateOf(0)
        private set

    init {
        undo.onChange = { revision++ }
    }

    private var nextId = 1

    /** A new mark's id, never one given before. */
    fun id(): Int = nextId++

    val selectedMark: Mark? get() = selected?.let { id -> marks.firstOrNull { it.id == id } }

    /** The state as a gesture starts, which [commit] records the change from. */
    private var gestureFrom: MarkupState? = null

    /** Whether the gesture begun was taken back (Escape or Undo mid-drag): its drag then changes nothing more. */
    private var abandoned = false

    /** Whether a drag or a text being typed is under way, which Escape and Undo take back first. */
    val gestureOpen: Boolean get() = gestureFrom != null

    /** Starts a gesture (a drag): changes through [live] show as they are made and undo as one, once [commit]ted. */
    fun begin() {
        gestureFrom = state
        abandoned = false
    }

    /** Shows [next] while a gesture is under way, recording nothing yet. */
    fun live(next: MarkupState) {
        if (abandoned) return
        if (gestureFrom == null) gestureFrom = state
        state = next
    }

    /** Ends the gesture begun: where it changed anything, one undo step named [name]. */
    fun commit(name: String) {
        val from = gestureFrom ?: return
        gestureFrom = null
        if (from != state) undo.record(Change(name, from, state))
    }

    /** Takes back the gesture begun, as Escape mid-drag does, leaving nothing to undo; the rest of its drag changes nothing. */
    fun abandon() {
        gestureFrom?.let {
            state = it
            abandoned = true
        }
        gestureFrom = null
    }

    /** Changes the state to [next] at once, as one undo step named [name]; nothing where it is no change. */
    fun change(name: String, next: MarkupState) {
        if (next == state) return
        undo.perform(Change(name, state, next))
    }

    // Each change ends the text being typed first, so the typing is its own step and the change one after it.
    fun add(mark: Mark) {
        finishText()
        change("Add {mark}".loc("mark" to mark.kind.noun.loc), state.copy(marks = marks + mark))
    }

    /** Replaces the mark of [mark]'s id with it. */
    fun replace(name: String, mark: Mark) {
        finishText()
        change(name, state.copy(marks = marks.map { if (it.id == mark.id) mark else it }))
    }

    fun delete(id: Int) {
        finishText()
        val mark = marks.firstOrNull { it.id == id } ?: return
        change("Delete {mark}".loc("mark" to mark.kind.noun.loc), state.copy(marks = marks.filter { it.id != id }))
        if (selected == id) selected = null
        if (editing == id) editing = null
    }

    /** Keeps [area] of the picture, or all of it where null, as one undo step. */
    fun cropTo(area: IntRect?) {
        finishText()
        change(if (area == null) "Keep the whole window".loc else "Crop".loc, state.copy(crop = area))
    }

    fun undo() {
        // Undo while typing a text takes the typing back; while dragging, the drag.
        if (editing != null) {
            editing = null
            if (editingNew) selected = null
        }
        if (gestureFrom != null) return abandon()
        undo.undo()
        forgetGone()
    }

    fun redo() {
        if (gestureFrom != null) return
        undo.redo()
        forgetGone()
    }

    /** Lets go of a pick or a text being typed whose mark an undo took away. */
    private fun forgetGone() {
        if (selected != null && marks.none { it.id == selected }) selected = null
        if (editing != null && marks.none { it.id == editing }) editing = null
    }

    /** Whether the text being typed was made by this typing, so that left empty it leaves nothing behind. */
    private var editingNew = false

    /** Starts typing into [mark], a text mark: [new], or one already on the picture. One undo step until [finishText]. */
    fun startText(mark: TextMark, new: Boolean) {
        finishText()
        begin()
        if (new) live(state.copy(marks = marks + mark))
        selected = mark.id
        editing = mark.id
        editingNew = new
    }

    /** Ends typing into the text mark being typed: kept as one undo step, or gone where it was left empty. */
    fun finishText() {
        val id = editing ?: return
        editing = null
        val mark = marks.firstOrNull { it.id == id } as? TextMark
        when {
            mark == null -> abandon()
            mark.text.isBlank() && editingNew -> {
                abandon()
                selected = null
            }
            mark.text.isBlank() -> {
                live(state.copy(marks = marks.filter { it.id != id }))
                commit("Delete text".loc)
                selected = null
            }
            else -> {
                commit(if (editingNew) "Add text".loc else "Edit text".loc)
                if (selected == id) selected = null
            }
        }
    }

    /** The top mark under [at] within [reach] picture pixels, or null. */
    fun markAt(at: Offset, reach: Float): Mark? = marks.lastOrNull { it.hit(at, reach) }

    /** One change of the marks or the crop, undone by putting the state back. */
    private inner class Change(override val name: String, val before: MarkupState, val after: MarkupState) : Edit {
        override fun apply() {
            state = after
        }

        override fun revert() {
            state = before
        }
    }
}

/** The marks, bottom first, and the part of the picture kept, all of it where [crop] is null. */
data class MarkupState(val marks: List<Mark>, val crop: IntRect?)

/** What a mark is, as its tool names it ([title]) and its undo steps do within their names ([noun]), each English, translated as shown. */
enum class MarkKind(val title: SourceText, val noun: SourceText, val id: String) {
    PEN("Pen", "pen", "pen"),
    HIGHLIGHTER("Highlighter", "highlighter", "highlighter"),
    ARROW("Arrow", "arrow", "arrow"),
    RECTANGLE("Rectangle", "rectangle", "rectangle"),
    ELLIPSE("Ellipse", "ellipse", "ellipse"),
    TEXT("Text", "text", "text"),
    PIXELATE("Pixelate", "pixelate", "pixelate"),
    REDACT("Redact", "redact", "redact"),
}

/**
 * A mark on the picture, in its pixels: its [colour] and its line's [width] (for text, the letters' height). Immutable:
 * a change makes a new one with the same [id].
 */
sealed class Mark {
    abstract val id: Int
    abstract val kind: MarkKind
    abstract val colour: Color
    abstract val width: Float

    /** The area it covers, its line's width included. */
    abstract val bounds: Rect

    /** Whether [at] is on it, within [reach]: on its line for an outline, anywhere inside for a filled area or text. */
    abstract fun hit(at: Offset, reach: Float): Boolean

    abstract fun moved(by: Offset): Mark

    abstract fun recoloured(colour: Color): Mark

    abstract fun widened(width: Float): Mark

    /** Its handles, which a drag resizes it from: a box's corners, an arrow's ends; none for a line drawn freehand or text. */
    open val handles: List<Offset> get() = emptyList()

    /** It with handle [index] dragged to [to]; [square] keeps a box square (a circle) or an arrow at a multiple of 45°. */
    open fun reshaped(index: Int, to: Offset, square: Boolean): Mark = this
}

/** A rectangle, an ellipse, or an area pixelated or covered ([kind]), from corner [a] to the opposite corner [b]. */
data class BoxMark(override val id: Int, override val kind: MarkKind, val a: Offset, val b: Offset, override val colour: Color, override val width: Float) : Mark() {
    init {
        require(kind in BOXES) { "$kind is not drawn in a box" }
    }

    val area: Rect get() = Rect(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y))

    /** Whether it fills its area (pixelate, redact) rather than drawing its outline. */
    val filled: Boolean get() = kind == MarkKind.PIXELATE || kind == MarkKind.REDACT

    override val bounds: Rect get() = if (filled) area else area.inflate(width / 2)

    override fun hit(at: Offset, reach: Float): Boolean {
        val area = area
        if (filled) return area.inflate(reach).contains(at)
        val edge = reach + width / 2
        return when (kind) {
            MarkKind.RECTANGLE -> area.inflate(edge).contains(at) && !area.deflate(edge).let { it.width > 0 && it.height > 0 && it.contains(at) }
            else -> ellipseDistance(area, at) <= edge
        }
    }

    override fun moved(by: Offset) = copy(a = a + by, b = b + by)
    override fun recoloured(colour: Color) = copy(colour = colour)
    override fun widened(width: Float) = copy(width = width)

    override val handles: List<Offset> get() = area.let { listOf(it.topLeft, it.topRight, it.bottomRight, it.bottomLeft) }

    override fun reshaped(index: Int, to: Offset, square: Boolean): Mark {
        val corners = handles
        val fixed = corners[(index + 2) % 4]
        return copy(a = fixed, b = if (square) squared(fixed, to) else to)
    }

    companion object {
        val BOXES = setOf(MarkKind.RECTANGLE, MarkKind.ELLIPSE, MarkKind.PIXELATE, MarkKind.REDACT)
    }
}

/** An arrow from [from] to its head at [to]. */
data class ArrowMark(override val id: Int, val from: Offset, val to: Offset, override val colour: Color, override val width: Float) : Mark() {
    override val kind get() = MarkKind.ARROW

    /** How long its head is along it, and how wide across: from its line's width, never less than a size that reads. */
    val headLength: Float get() = max(width * 4.5f, MIN_HEAD)

    override val bounds: Rect get() = Rect(min(from.x, to.x), min(from.y, to.y), max(from.x, to.x), max(from.y, to.y)).inflate(headLength / 2)

    override fun hit(at: Offset, reach: Float) = segmentDistance(at, from, to) <= reach + max(width / 2, headLength / 3)

    override fun moved(by: Offset) = copy(from = from + by, to = to + by)
    override fun recoloured(colour: Color) = copy(colour = colour)
    override fun widened(width: Float) = copy(width = width)

    override val handles: List<Offset> get() = listOf(from, to)

    override fun reshaped(index: Int, to: Offset, square: Boolean): Mark {
        val fixed = if (index == 0) this.to else from
        val moved = if (square) snapped45(fixed, to) else to
        return if (index == 0) copy(from = moved) else copy(to = moved)
    }

    private companion object {
        const val MIN_HEAD = 12f
    }
}

/** A line drawn freehand through [points], with a pen or, translucent and broad, a highlighter ([kind]). */
data class LineMark(override val id: Int, override val kind: MarkKind, val points: List<Offset>, override val colour: Color, override val width: Float) : Mark() {
    init {
        require(kind == MarkKind.PEN || kind == MarkKind.HIGHLIGHTER) { "$kind is not drawn freehand" }
        require(points.isNotEmpty()) { "a line has a point" }
    }

    override val bounds: Rect
        get() {
            var left = Float.MAX_VALUE
            var top = Float.MAX_VALUE
            var right = -Float.MAX_VALUE
            var bottom = -Float.MAX_VALUE
            for (p in points) {
                left = min(left, p.x); top = min(top, p.y); right = max(right, p.x); bottom = max(bottom, p.y)
            }
            return Rect(left, top, right, bottom).inflate(width / 2)
        }

    override fun hit(at: Offset, reach: Float): Boolean {
        val edge = reach + width / 2
        if (points.size == 1) return (points[0] - at).getDistance() <= edge
        return points.zipWithNext().any { (p, q) -> segmentDistance(at, p, q) <= edge }
    }

    override fun moved(by: Offset) = copy(points = points.map { it + by })
    override fun recoloured(colour: Color) = copy(colour = colour)
    override fun widened(width: Float) = copy(width = width)
}

/**
 * Words at [at], the top left of their first line, [width] high, in [colour], laid out [size] large in picture pixels
 * (by [MarkupDrawing.fitted], whenever its words or height change).
 */
data class TextMark(
    override val id: Int,
    val at: Offset,
    val text: String,
    override val colour: Color,
    override val width: Float,
    val size: androidx.compose.ui.geometry.Size = androidx.compose.ui.geometry.Size.Zero,
) : Mark() {
    override val kind get() = MarkKind.TEXT

    override val bounds: Rect get() = Rect(at, size)

    override fun hit(at: Offset, reach: Float) = bounds.inflate(reach).contains(at)

    override fun moved(by: Offset) = copy(at = at + by)
    override fun recoloured(colour: Color) = copy(colour = colour)
    override fun widened(width: Float) = copy(width = width)
}

/** The point [to] moved so the box from [from] to it is square, its side the longer of the two. */
internal fun squared(from: Offset, to: Offset): Offset {
    val dx = to.x - from.x
    val dy = to.y - from.y
    val side = max(abs(dx), abs(dy))
    return Offset(from.x + if (dx < 0) -side else side, from.y + if (dy < 0) -side else side)
}

/** The point [to] turned about [from] to the nearest multiple of 45°, as far away. */
internal fun snapped45(from: Offset, to: Offset): Offset {
    val d = to - from
    val length = hypot(d.x, d.y)
    if (length == 0f) return to
    val step = (kotlin.math.PI / 4).toFloat()
    val angle = (atan2(d.y, d.x) / step).roundToInt() * step
    return Offset(from.x + cos(angle) * length, from.y + sin(angle) * length)
}

/** How far [at] is from the segment [p] to [q]. */
internal fun segmentDistance(at: Offset, p: Offset, q: Offset): Float {
    val d = q - p
    val length2 = d.x * d.x + d.y * d.y
    val t = if (length2 == 0f) 0f else (((at.x - p.x) * d.x + (at.y - p.y) * d.y) / length2).coerceIn(0f, 1f)
    return (at - (p + d * t)).getDistance()
}

/**
 * How far [at] is from the outline of the ellipse filling [area], near enough: the radial distance, exact on the axes
 * and within a few per cent elsewhere for the shapes people draw.
 */
internal fun ellipseDistance(area: Rect, at: Offset): Float {
    val rx = area.width / 2
    val ry = area.height / 2
    val c = area.center
    val dx = at.x - c.x
    val dy = at.y - c.y
    if (rx <= 0f || ry <= 0f) return segmentDistance(at, Offset(area.left, area.top), Offset(area.right, area.bottom))
    val k = sqrt((dx * dx) / (rx * rx) + (dy * dy) / (ry * ry))
    if (k == 0f) return min(rx, ry)
    val r = hypot(dx, dy)
    return abs(r - r / k)
}
