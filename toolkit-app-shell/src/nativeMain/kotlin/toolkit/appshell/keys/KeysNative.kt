package toolkit.appshell.keys

import androidx.compose.ui.input.key.Key

actual val Key.code: Int get() = KEY_CODES[this] ?: KeyCodes.UNDEFINED

// The chords a native window's system keeps for itself are asked for by its window host, which gives them to the keymap
// as it opens; the keymap asks nothing itself.
internal actual fun learnSystemKeys(keymap: Keymap<*>) = Unit
