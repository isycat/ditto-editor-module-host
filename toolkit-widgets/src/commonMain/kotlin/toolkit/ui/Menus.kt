package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Menu
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuHeading
import com.isycat.compose.ditto.MenuLine
import toolkit.text.SourceText
import com.isycat.compose.ditto.MenuItem as DittoMenuItem

/**
 * A menu entry: an action with an optional shortcut, or a separator when [label] is null. One with [children] opens
 * them as a menu beside it instead, as the pointer rests on it.
 *
 * [Stable], as is every public class whose file has top-level properties too (AppShellPageTest): on the web Compose
 * otherwise reads whether it is from a value that is only set as the first of those properties is used, so that a
 * composition after that takes what the one before remembered for something else, and the page stops.
 */
@Stable
class MenuItem(
    val label: String?,
    val shortcut: String? = null,
    val icon: ImageVector? = null,
    val enabled: Boolean = true,
    val checked: Boolean? = null,
    val children: List<MenuItem>? = null,
    /** What quick search finds it as, when its label leans on the submenu it is in: "Create cube" for Shape › Cube. */
    val searchAs: String? = null,
    /** A line saying more, shown on resting on it: why a greyed entry cannot run, as "Select something first". */
    val tip: String? = null,
    /** Dimmer words after the label telling it from others of the same name, as the directory a file opened lately is in. */
    val detail: String? = null,
    /** Whether it heads the menu, naming what the menu acts on, rather than being a choice. */
    val header: Boolean = false,
    /** Whether it takes something away for good: red, and best the last. */
    val deletes: Boolean = false,
    val action: () -> Unit = {},
) {
    /** The same entry under another [label], or with another [icon]: a host's own, as a program shows it. */
    fun shownAs(label: String? = this.label, icon: ImageVector? = this.icon): MenuItem =
        MenuItem(label, shortcut, icon, enabled, checked, children, searchAs, tip, detail, header, deletes, action)

    companion object {
        val SEPARATOR = MenuItem(null)

        /** A heading naming what a menu acts on, as a right-click's names the entity clicked. */
        fun heading(label: String) = MenuItem(label, enabled = false, header = true)

        /** Why entries that act on the selection are greyed while nothing is selected. */
        const val NEEDS_SELECTION: SourceText = "Select something first"
    }
}

/** The application's [CommandFailures], which menus report to; none, as in tests, and a failing command throws. */
val LocalCommandFailures = androidx.compose.runtime.staticCompositionLocalOf<CommandFailures?> { null }

/**
 * Runs [action], the command a person chose, called [label]: one that fails, as on a full disk or a file another
 * program holds, says so through [failures] rather than taking the application down. Without them, as in tests, it
 * throws.
 */
fun runCommand(label: String?, failures: CommandFailures?, action: () -> Unit) {
    try {
        action()
    } catch (failure: Exception) {
        if (failures == null) throw failure
        failures.failed("${label?.removeSuffix("…") ?: "That"} failed: ${failure.message ?: failure::class.simpleName}", failure)
    }
}

/**
 * A popup menu of [items]: a right-click's at [at], the point in the window where it landed, kept inside the window;
 * under its anchor when [below], as a menu bar's or a button's opens; or else at [offset] from the anchor's corner. It
 * closes on a choice, a click elsewhere or Escape; a choice calls [onChosen], from a submenu too.
 */
@Composable
fun PopupMenu(
    items: List<MenuItem>,
    onDismiss: () -> Unit,
    offset: IntOffset = IntOffset(0, 0),
    minWidth: Dp = 200.dp,
    onChosen: () -> Unit = onDismiss,
    below: Boolean = false,
    /** Where in the window a right-click landed, from [WindowPlace.at], for the menu to open there; null for anchored. */
    at: IntOffset? = null,
    /**
     * The entries whose submenus show as it opens, by their labels, this menu's first and its submenu's next, as a tour of
     * the interface opens them; none by default.
     */
    opened: List<String> = emptyList(),
    /**
     * Whether its rows take letters ([menuLetters]): a row's letter pressed while the menu has the keyboard runs the row,
     * or opens its submenu, as a click does.
     */
    letters: Boolean = false,
    /** What marks its rows, the first `[tags]:0`, for what finds them by their place; none where null. */
    tags: String? = null,
) {
    val failures = LocalCommandFailures.current
    val gap = with(LocalDensity.current) { 4.dp.roundToPx() }
    val place = remember(below, offset, gap, at) { if (at != null) AtPoint(at) else if (below) BelowAnchor(gap) else AtAnchor(offset = offset) }
    Menu(
        onDismiss, place, onChosen, minWidth, tag = tags, opened = opened,
        letters = if (letters) ::lettersOf else null,
    ) { items.inDitto(failures) }
}

/** These entries as the design's menu lists them, a failing command's failure told to [failures]. */
fun List<MenuItem>.inDitto(failures: CommandFailures?): List<MenuEntry> = map { item ->
    when {
        item.label == null -> MenuLine
        item.header -> MenuHeading(item.label)
        else -> DittoMenuItem(
            item.label, item.icon.takeUnless { item.checked == true }, item.shortcut.orEmpty(), item.checked == true, item.enabled,
            why = if (item.enabled) "" else item.tip.orEmpty(), about = item.tip.orEmpty(), detail = item.detail.orEmpty(),
            submenu = item.children?.let { { it.inDitto(failures) } }, deletes = item.deletes,
        ) { runCommand(item.label, failures, item.action) }
    }
}

/** The letter that picks each row of a menu, from the rows' [labels] ([menuLetters]). */
fun lettersOf(labels: List<String>): List<Char?> = menuLetters(labels).mapIndexed { row, letter -> letter?.let { labels[row][it].uppercaseChar() } }

/** The letters a menu's rows take: those a key types. */
private val LETTERS = 'A'..'Z'

/**
 * Where in each of [labels], rows of one menu in order, the letter that picks it stands: the first letter of the first
 * word whose first letter no row before it took, else the first letter of it no row before it took. A row whose letters
 * are all taken takes one from a row before it that can move to another of its own, so every row has a letter wherever
 * the letters allow. Null only where none can be found. Worked out from the labels as shown, so a translated menu has
 * its own letters.
 */
fun menuLetters(labels: List<String>): List<Int?> {
    val choices = labels.map { label ->
        // Only letters a key types: a translated row's é or Cyrillic letter is no key on the keyboard's letter keys.
        val pressable = { at: Int -> label[at].uppercaseChar() in LETTERS }
        val starts = label.indices.filter { at -> pressable(at) && (at == 0 || !label[at - 1].isLetterOrDigit()) }
        (starts + label.indices.filter(pressable)).distinctBy { label[it].uppercaseChar() }
    }
    val holder = mutableMapOf<Char, Int>()
    val at = arrayOfNulls<Int>(labels.size)
    fun letter(row: Int, choice: Int) = labels[row][choice].uppercaseChar()

    // A letter for [row]: a free one in its order of choice, else one whose holder finds another, each row asked once.
    fun place(row: Int, asked: MutableSet<Int>): Boolean {
        choices[row].firstOrNull { letter(row, it) !in holder }?.let { choice ->
            at[row] = choice
            holder[letter(row, choice)] = row
            return true
        }
        for (choice in choices[row]) {
            val other = holder.getValue(letter(row, choice))
            if (!asked.add(other)) continue
            if (place(other, asked)) {
                at[row] = choice
                holder[letter(row, choice)] = row
                return true
            }
        }
        return false
    }
    labels.indices.forEach { row -> if (choices[row].firstOrNull { letter(row, it) !in holder } != null) place(row, mutableSetOf(row)) }
    labels.indices.filter { at[it] == null }.forEach { row -> place(row, mutableSetOf(row)) }
    return at.toList()
}
