package toolkit.appshell.keys

import androidx.compose.ui.input.key.Key

actual val Key.code: Int get() = KEY_CODES[this] ?: KeyCodes.UNDEFINED

/** A key [KEY_NAMES] does not name, by its code: a native system has no names of its own for the toolkit's codes. */
internal actual fun keyName(key: Int): String = "Key $key"

// The chords a native window's system keeps for itself are asked for by its window host, which gives them to the keymap
// as it opens; the keymap asks nothing itself.
internal actual fun learnSystemKeys(keymap: Keymap<*>) = Unit

/** Whether the program runs on macOS, whose keys are Cmd's where others' are Ctrl's. */
@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
internal actual val systemIsMac: Boolean = Platform.osFamily == OsFamily.MACOSX
