package toolkit.appshell.keys

/** A key [KEY_NAMES] does not name, by its code: the browser has no names of its own for Java's codes. */
internal actual fun keyName(key: Int): String = "Key $key"

internal actual val systemIsMac: Boolean = navigatorPlatform().startsWith("Mac")

private fun navigatorPlatform(): String = js("globalThis.navigator ? globalThis.navigator.platform : ''")
