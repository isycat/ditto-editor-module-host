package toolkit.appshell.keys

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import toolkit.text.Catalog
import toolkit.text.English
import toolkit.text.Languages
import toolkit.text.messageId
import toolkit.ui.EditorTheme
import toolkit.ui.Metrics
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The keyboard page's rows: a command's name is shown whole, on a second line where one is too short for it (EDITOR-13). */
@OptIn(ExperimentalTestApi::class)
class KeyboardPageTest {
    @AfterTest
    fun english() {
        Languages.current = English
    }

    private val long = "Den nächsten Weg behalten: beide Hälften, die linke oder die rechte"

    @Test
    fun aNameTooLongForItsLineTakesASecondAndItsRowGrows() = runComposeUiTest {
        val commands = listOf("Eins", "Zwei", long, "Drei").mapIndexed { i, name -> ProgramCommand("command-$i", name, "", "Datei", emptyList()) }
        val keymap = Keymap(commands, mac = false)
        setContent { EditorTheme { KeyboardPage(keymap, Modifier.width(560.dp).height(600.dp)) } }
        fun bounds(name: String) = onNodeWithText(name).getUnclippedBoundsInRoot()
        val row = Metrics.rowHeight + 2.dp
        assertEquals(row, bounds("Zwei").top - bounds("Eins").top, "a name that fits stands in a row as high as ever")
        assertTrue(bounds(long).height > bounds("Eins").height * 1.5f, "the long name is ${bounds(long).height} tall")
        assertTrue(bounds(long).top >= bounds("Zwei").bottom && bounds("Drei").top >= bounds(long).bottom, "no row overlaps another")
    }

    @Test
    fun keysTooLongForOneLineTakeASecondAndTheirRowGrows() = runComposeUiTest {
        Languages.current = Catalog.of("de", listOf("Ctrl" to "Strg", "Left" to "Nach-links", "Home" to "Pos1").map { (key, german) -> "${messageId(key, "a key")} = $german" })
        fun command(name: String, vararg keys: KeyChord) = ProgramCommand(name, name, "", "Datei", keys.toList())
        val left = KeyChord(KeyCodes.LEFT, control = true, alt = true)
        val chord = KeyChord(KeyCodes.LEFT, control = true, then = left)
        val commands = listOf(
            command("Eins", KeyChord(KeyCodes.HOME), KeyChord(KeyCodes.HOME, control = true)), command("Zwei", left, KeyChord(KeyCodes.LEFT, control = true)),
            command("Drei", chord), command("Vier"),
        )
        setContent { EditorTheme { KeyboardPage(Keymap(commands, mac = false), Modifier.width(560.dp).height(600.dp)) } }
        fun bounds(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(bounds("keys Eins Pos1").top, bounds("keys Eins Strg+Pos1").top, "keys that fit stand on one line")
        val first = bounds("keys Zwei Strg+Alt+Nach-links")
        val second = bounds("keys Zwei Strg+Nach-links")
        assertTrue(second.top >= first.bottom && second.left == first.left, "the second goes below the first: $first, $second")
        fun name(text: String) = onNodeWithText(text).getUnclippedBoundsInRoot()
        val whole = bounds("keys Drei Strg+Nach-links Strg+Alt+Nach-links")
        assertTrue(whole.height > first.height * 1.5f, "a chord of two keys breaks between them: $whole")
        assertTrue(whole.top >= second.bottom && name("Vier").top >= whole.bottom, "no row overlaps another")
    }

    @Test
    fun theGroupsThatDoNotFitOnOneLineGoOntoASecond() = runComposeUiTest {
        val groups = listOf("Datei", "Bearbeiten", "Umgebungsansicht", "Werkzeuge", "Ansicht", "Fensterverwaltung", "Hilfe und Rückmeldung")
        val keymap = Keymap(groups.mapIndexed { i, group -> ProgramCommand("command-$i", "Befehl $i", "", group, emptyList()) }, mac = false)
        setContent { EditorTheme { KeyboardPage(keymap, Modifier.width(420.dp).height(600.dp)) } }
        // The line of groups comes before the list, whose headings say the same.
        fun named(group: String) = onAllNodesWithText(group)[0].getUnclippedBoundsInRoot()
        assertTrue(named(groups.last()).top >= named(groups.first()).bottom, "the last group is on a line of its own")
        for (group in groups) assertTrue(named(group).right <= 420.dp && named(group).width > 20.dp, "$group is within the page, whole: ${named(group)}")
    }
}
