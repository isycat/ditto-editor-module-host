package toolkit.appshell.keys

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import toolkit.ui.EditorTheme
import toolkit.ui.Metrics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The keyboard page's rows: a command's name is shown whole, on a second line where one is too short for it (EDITOR-13). */
@OptIn(ExperimentalTestApi::class)
class KeyboardPageTest {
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
