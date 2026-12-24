package toolkit.appshell.keys

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.isycat.compose.ditto.ButtonGroup
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.NoticeBar
import toolkit.text.loc
import toolkit.ui.Icons

/**
 * The question a program asks on its first start for the person, where it ships other programs' keys ([KeyPreset]):
 * which keys they want, its own ([program]'s, the standard scheme) or another program's. A notice over the window, which
 * takes no keyboard and leaves the window usable meanwhile; closing it keeps the program's own keys. Either answer is kept,
 * so it is asked once; the keys page changes it later.
 */
@Composable
fun KeySchemeBar(keymap: Keymap<*>, program: String) {
    if (!keymap.asking) return
    val schemes = listOf(Choice(Keymap.STANDARD, "{program}'s".loc("program" to program))) + keymap.presets.map { Choice(it.name, it.name) }
    NoticeBar(
        "Which keys do you want? Preferences ▸ Keyboard changes them later.".loc, Modifier.testTag("key scheme question"), icon = Icons.Keyboard,
        aside = { ButtonGroup(schemes, Keymap.STANDARD, { keymap.startWith(it) }) }, onClose = { keymap.startWith(Keymap.STANDARD) },
    )
}
