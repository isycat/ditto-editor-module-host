package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.History
import com.isycat.compose.ditto.TitleWindow
import com.isycat.compose.ditto.titleBarHeight
import toolkit.ui.model.DocumentHistory
import toolkit.ui.model.HistoryStep

// What a program's windows and pages give the ditto design's title bar (com.isycat.compose.ditto.TitleBar).

/**
 * The program's own icon, which a window's title bar shows where the window names none of its own: given by the
 * program as it starts its interface (a product's logo); none where it gives none.
 */
val LocalAppIcon = staticCompositionLocalOf<Painter?> { null }

/**
 * The window a title bar stands in for the system's: what its buttons and empty part do to it. Each system's window
 * gives its own ([maximised] read in composition, so the buttons follow it).
 */
interface WindowControls {
    val maximised: Boolean

    fun minimise()

    fun toggleMaximised()

    /** Starts the system's own move of the window from the pointer, as a press on a caption does. */
    fun move()

    /** The room the system's own buttons take at the bar's left, in the desktop's units, where the system keeps them there, as on a Mac: the bar then draws none. */
    val systemButtons: Dp get() = 0.dp

    /** The bar is [tall], in the desktop's units: for the system's own buttons to stand in the middle of it. */
    fun barIs(tall: Dp) {}

    /** Whether the system offers places for the window over the maximise button, as Windows 11's snap layouts: it is then told where that is. */
    val offersPlaces: Boolean get() = false

    /** Where the bar's maximise button is, in the window's pixels; null once there is none. */
    fun maximiseButtonAt(area: Rect?) {}
}

/** The window of [controls] as the title bar takes it: its buttons as far apart as Windows spaces its own where [wide], its X doing [onClose]. */
@Composable
fun rememberTitleWindow(controls: WindowControls, wide: Boolean, onClose: () -> Unit): TitleWindow {
    val closes by rememberUpdatedState(onClose)
    val spaced by rememberUpdatedState(wide)
    // The desktop's units are not the interface's where the person has it larger or smaller.
    val scale by rememberUpdatedState(LocalInterfaceSize.current)
    val tall = titleBarHeight * scale
    SideEffect { controls.barIs(tall) }
    // The same one while the window is, or a click's second press would not know of the first.
    return remember(controls) {
        object : TitleWindow {
            override val maximised: Boolean get() = controls.maximised
            override val buttonWidth: Dp get() = if (spaced) WIDE_WINDOW_BUTTON else WINDOW_BUTTON
            override fun minimise() = controls.minimise()
            override fun toggleMaximised() = controls.toggleMaximised()
            override fun close() = closes()
            override fun startMove() = controls.move()
            override val offersPlaces: Boolean get() = controls.offersPlaces
            override fun maximiseButtonAt(area: Rect?) = controls.maximiseButtonAt(area)
            override val systemButtons: Dp get() = controls.systemButtons / scale
        }
    }
}

/** How wide each of the window's own buttons is: close together, or as far apart as Windows spaces its own. */
private val WINDOW_BUTTON = 34.dp
private val WIDE_WINDOW_BUTTON = 46.dp

/** The keys [label] says ("Ctrl+Space", or a Mac's "⇧⌘S"), each for a cap of its own; none for none. */
fun keyCaps(label: String?): List<String> = when {
    label.isNullOrEmpty() -> emptyList()
    label.length > 1 && label[0] in MAC_MODIFIERS -> listOf(label.take(1)) + keyCaps(label.drop(1))
    label == "+" -> listOf(label)
    // A key whose own name ends so: "Ctrl++", and the number pad's, "Ctrl+Num +".
    label.endsWith('+') -> label.dropLast(1).let { keyCaps(it.substringBeforeLast('+', "")) + (it.substringAfterLast('+') + "+") }
    else -> label.split('+')
}

/** macOS's modifier keys, as [toolkit.appshell.keys.MacKeySigns] writes them. */
private const val MAC_MODIFIERS = "⌃⌥⇧⌘"

/**
 * [undo]'s steps for a title bar's undo and redo and the lists beside them, named as it names them, with the keys that
 * take them ([undoKeys], [redoKeys]): [onUndo] and [onRedo] take one, several go to that point of its history. An undo
 * stack tells no one of its changes, so what holds this is composed again as its document's edits are.
 */
fun titleHistory(undo: DocumentHistory?, undoKeys: String?, redoKeys: String?, onUndo: () -> Unit, onRedo: () -> Unit): History = History(
    undo = StepNames { undo?.history.orEmpty().asReversed() },
    redo = StepNames { undo?.future.orEmpty() },
    undoKeys = keyCaps(undoKeys),
    redoKeys = keyCaps(redoKeys),
    onUndo = { steps -> if (steps == 1) onUndo() else undo?.let { it.jumpTo(it.history.size - steps) } },
    onRedo = { steps -> if (steps == 1) onRedo() else undo?.let { it.jumpTo(it.history.size + steps) } },
    undoName = undo?.undoLabel.orEmpty(),
    redoName = undo?.redoLabel.orEmpty(),
    undoTag = UNDO_STEPS_TAG,
    redoTag = REDO_STEPS_TAG,
)

/** What marks undo's list of steps and its rows (`undo-steps:0` the next step back), and redo's. */
const val UNDO_STEPS_TAG = "undo-steps"
const val REDO_STEPS_TAG = "redo-steps"

/** The names of the steps [read] gives, as they stand when they are asked for. */
private class StepNames(private val read: () -> List<HistoryStep>) : AbstractList<String>() {
    override val size: Int get() = read().size
    override fun get(index: Int): String = read()[index].name

    // One reading for them all.
    override fun iterator(): Iterator<String> = read().map { it.name }.iterator()
}
