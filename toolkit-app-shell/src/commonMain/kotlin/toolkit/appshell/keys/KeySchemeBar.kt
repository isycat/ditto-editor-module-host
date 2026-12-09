package toolkit.appshell.keys

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import toolkit.text.loc
import toolkit.ui.Button
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.Theme

/**
 * The question a program asks on its first start for the person, where it ships other programs' keys ([KeyPreset]):
 * which keys they want, its own ([program]'s, the standard scheme) or another program's. A bar under the tab bar, which
 * takes no keyboard and leaves the window usable meanwhile; closing it keeps the program's own keys. Either answer is kept,
 * so it is asked once; the keys page changes it later.
 */
@Composable
fun KeySchemeBar(keymap: Keymap<*>, program: String) {
    if (!keymap.asking) return
    val colors = Theme.colors
    Column(Modifier.fillMaxWidth().testTag("key scheme question")) {
        Row(
            Modifier.fillMaxWidth().height(40.dp).background(colors.panelRaised).padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Keyboard, size = 14.dp, tint = colors.accent)
            Spacer(Modifier.width(10.dp))
            Label(
                "Which keys do you want? Preferences ▸ Keyboard changes them later.".loc,
                Modifier.weight(1f), style = Theme.type.body, color = colors.text, maxLines = 1,
            )
            Spacer(Modifier.width(12.dp))
            Button("{program}'s".loc("program" to program), Modifier.testTag("keys ${Keymap.STANDARD}"), primary = true) { keymap.startWith(Keymap.STANDARD) }
            for (preset in keymap.presets) {
                Spacer(Modifier.width(8.dp))
                Button(preset.name, Modifier.testTag("keys ${preset.name}")) { keymap.startWith(preset.name) }
            }
            Spacer(Modifier.width(6.dp))
            IconButton(Icons.Close, "Keep {program}'s keys".loc("program" to program), size = 20.dp, tint = colors.textMuted) { keymap.startWith(Keymap.STANDARD) }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
    }
}
