package toolkit.appshell.keys

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsSection
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import toolkit.appshell.PreferencesContent
import toolkit.appshell.PreferencesPage
import toolkit.text.Catalog
import toolkit.text.English
import toolkit.text.Languages
import toolkit.text.messageId
import toolkit.ui.EditorTheme
import toolkit.ui.Icons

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
        setContent { EditorTheme { KeyboardPage(keymap, Modifier.width(760.dp).height(600.dp)) } }
        fun bounds(name: String) = onNodeWithText(name).getUnclippedBoundsInRoot()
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
        setContent { EditorTheme { KeyboardPage(Keymap(commands, mac = false), Modifier.width(760.dp).height(600.dp)) } }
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
    fun theListOfPreferencesHasItsGroupsAndTheSearchThereFindsCommandsByNameAndKeys() = runComposeUiTest {
        val keymap = Keymap(listOf("Files" to KeyCodes.HOME, "Window" to KeyCodes.LEFT).map { (group, key) -> ProgramCommand("command-$group", "Do $group", "", group, listOf(KeyChord(key))) }, mac = false)
        val general = PreferencesPage.of("General", Icons.Settings, "") { listOf(SettingsSection("Look", listOf(Setting("Language") {}))) }
        val pages = listOf(general, keyboardPreferences(keymap))
        setContent { EditorTheme { PreferencesContent(pages, pages[1], Modifier.width(1000.dp).height(600.dp)) {} } }
        // Each in the list at the left and over its commands.
        for (group in listOf("Files", "Window")) onAllNodesWithText(group).assertCountEquals(2)
        onNodeWithContentDescription("Search settings").performTextInput("Home")
        waitForIdle()
        onNodeWithText("Do Files").assertExists()
        onNodeWithText("Do Window").assertDoesNotExist()
        onNodeWithText("Language").assertDoesNotExist()
        onNodeWithContentDescription("Search settings").performTextReplacement("lang")
        waitForIdle()
        onNodeWithText("Language").assertExists()
    }

    /** Under 600 wide a command's name stands above its keys, and each can be left without keys though nothing points at it. */
    @Test
    fun underSixHundredWideTheKeysHaveTheWidthBelowTheName() = runComposeUiTest {
        val keymap = Keymap(listOf(ProgramCommand("inspect", "Inspect", "", "View", listOf(KeyChord(KeyCodes.F1)))), mac = false)
        val pages = listOf(keyboardPreferences(keymap))
        setContent { EditorTheme { PreferencesContent(pages, pages[0], Modifier.width(390.dp).height(600.dp), listed = false) {} } }
        val name = onNodeWithText("Inspect").getUnclippedBoundsInRoot()
        assertTrue(onNodeWithTag("keys inspect F1", useUnmergedTree = true).getUnclippedBoundsInRoot().top >= name.bottom)
        assertTrue(onNodeWithTag("scheme remove").getUnclippedBoundsInRoot().right <= 390.dp, "nothing is cut off")
        onNodeWithContentDescription("Leave it without keys; its menu still runs it").performClick()
        waitForIdle()
        assertTrue(keymap.chords(keymap.commands.single()).isEmpty())
    }

    /** In a window 700 wide, with the list of pages beside them. */
    @Test
    fun inANarrowWindowTheKeysAndWhereTheyActKeepRoomForAllOfThem() = runComposeUiTest {
        val command = ProgramCommand("redo", "Redo", "Does it again", "Editing", listOf(KeyChord(KeyCodes.Z, control = true, shift = true)))
        val keymap = Keymap(listOf(command), mac = false, scopes = listOf(KeyScope.DOCUMENT, KeyScope.EVERYWHERE))
        val pages = listOf(keyboardPreferences(keymap))
        var width by mutableStateOf(700.dp)
        setContent { EditorTheme { PreferencesContent(pages, pages[0], Modifier.width(width).height(600.dp)) {} } }
        fun keys() = onNodeWithTag("keys redo Ctrl+Shift+Z", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val where = onNodeWithTag("where redo").getUnclippedBoundsInRoot()
        assertTrue(keys().top >= onNodeWithText("Redo").getUnclippedBoundsInRoot().bottom, "under the name")
        assertTrue(where.right <= 700.dp && where.right - where.left > 130.dp, "$where")
        val narrow = keys()
        assertTrue(narrow.right < where.left)
        width = 1000.dp
        waitForIdle()
        assertTrue(keys().top < onNodeWithText("Does it again").getUnclippedBoundsInRoot().bottom, "beside the name")
        assertEquals(keys().right - keys().left, narrow.right - narrow.left, "no key is cut")
    }

    /** As a modelling program declares its keys: a fillet of an edge and one in a sketch, each acting where it starts. */
    private fun fillets(headed: Boolean): List<KeyDeclaration> {
        val context = KeyContext("cad", "Modelling")
        val sketch = ShownKeyScope("cad.sketch", "In a sketch", "in a sketch", Icons.Rename)
        return listOf(
            KeyDeclaration("fillet", "Fillet", "", context, emptyList(), scopes = listOf(KeyScope.EVERYWHERE, sketch), heading = if (headed) "Create" else ""),
            KeyDeclaration("sketch-fillet", "Fillet", "", context, emptyList(), scopes = listOf(sketch, KeyScope.EVERYWHERE), heading = if (headed) "Sketch" else ""),
            KeyDeclaration("line", "Line", "", context, emptyList(), scopes = listOf(sketch, KeyScope.EVERYWHERE), heading = if (headed) "Sketch" else ""),
            KeyDeclaration("frame", "Frame all", "", context, emptyList(), scopes = listOf(KeyScope.EVERYWHERE, sketch), heading = if (headed) "View" else ""),
        )
    }

    private val zoom = ProgramCommand("zoom", "Zoom in", "", "View", emptyList())

    @Test
    fun twoKeysOfOneNameSayWhereTheyAct() = runComposeUiTest {
        val keymap = Keymap(listOf(zoom), mac = false)
        setContent { EditorTheme { KeyboardPage(keymap, Modifier.width(760.dp).height(900.dp), sections = listOf(KeySection("Modelling", fillets(headed = false)))) } }
        onNodeWithText("Everywhere").assertExists()
        // Once: Line, which has its name to itself, says nothing under it.
        onNodeWithText("In a sketch").assertExists()
        onNodeWithTag("scope cad/sketch-fillet EVERYWHERE").performClick()
        waitForIdle()
        onNodeWithText("In a sketch and everywhere").assertExists()
    }

    @Test
    fun thePlacesKeysMayActInStandInOneOrderOnEveryRow() = runComposeUiTest {
        val keys = fillets(headed = false)
        val keymap = Keymap(listOf(zoom), mac = false, scopes = keys[0].scopes)
        setContent { EditorTheme { KeyboardPage(keymap, Modifier.width(760.dp).height(900.dp), sections = listOf(KeySection("Modelling", keys))) } }
        fun left(key: String, scope: String) = onNodeWithTag("scope cad/$key $scope").getUnclippedBoundsInRoot().left
        for (scope in listOf("EVERYWHERE", "cad.sketch")) assertEquals(left("fillet", scope), left("sketch-fillet", scope))
    }

    @Test
    fun aModulesKeysStandUnderTheHeadingsTheyGiveAmongTheCommands() = runComposeUiTest {
        val keymap = Keymap(listOf(zoom), mac = false)
        val pages = listOf(keyboardPreferences(keymap, sections = listOf(KeySection("Modelling", fillets(headed = true)))))
        setContent { EditorTheme { PreferencesContent(pages, pages[0], Modifier.width(1000.dp).height(900.dp)) {} } }
        // Each in the list at the left and over its keys, the program's own View once and with the module's in it.
        for (heading in listOf("View", "Create", "Sketch")) onAllNodesWithText(heading).assertCountEquals(2)
        onNodeWithText("Modelling").assertDoesNotExist()
        onNodeWithText("In a sketch").assertDoesNotExist()
        fun top(name: String) = onNodeWithText(name).getUnclippedBoundsInRoot().top
        val create = onAllNodesWithText("Create")[1].getUnclippedBoundsInRoot().top
        assertTrue(top("Zoom in") < top("Frame all") && top("Frame all") < create, "one section")
    }

    @Test
    fun aModifierAloneIsRecordedAsItIsLetGoAndShown() = runComposeUiTest {
        val command = ProgramCommand("inspect", "Inspect", "", "View", listOf(KeyChord(KeyCodes.F1)))
        val keymap = Keymap(listOf(command), mac = false)
        setContent { EditorTheme { KeyboardPage(keymap, Modifier.width(760.dp).height(600.dp)) } }
        onNodeWithTag("keys inspect F1", useUnmergedTree = true).performClick()
        waitForIdle()
        val page = onNode(isFocused())
        page.performKeyInput { keyDown(Key.AltLeft); keyDown(Key.Q); keyUp(Key.Q); keyUp(Key.AltLeft) }
        onNodeWithText("Alt+Q, then Enter or a second key").assertExists()
        page.performKeyInput { pressKey(Key.Escape) }
        onNodeWithTag("keys inspect F1", useUnmergedTree = true).performClick()
        waitForIdle()
        onNode(isFocused()).performKeyInput { pressKey(Key.AltLeft) }
        onNodeWithText("Alt, then Enter").assertExists()
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf(KeyChord.alone(KeyCodes.ALT)), keymap.chords(command))
        onNodeWithTag("keys inspect Alt", useUnmergedTree = true).assertExists()
    }
}
