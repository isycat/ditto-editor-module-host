package toolkit.appshell.keys

/** A key [KEY_NAMES] does not name, by its code: a native system has no names of its own for the toolkit's codes. */
internal actual fun keyName(key: Int): String = "Key $key"

/** Whether the program runs on macOS, whose keys are Cmd's where others' are Ctrl's. */
@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
internal actual val systemIsMac: Boolean = Platform.osFamily == OsFamily.MACOSX
