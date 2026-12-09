package toolkit.appshell.keys

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whether a keys page is recording the keys for a command or action: every key, as pressed, is the recording's then,
 * so the program's own keys (a two-key chord's first key, a double tap, Save) stand aside meanwhile.
 */
object KeyRecording {
    var active: Boolean by toolkit.text.processStateOf(false)
}
