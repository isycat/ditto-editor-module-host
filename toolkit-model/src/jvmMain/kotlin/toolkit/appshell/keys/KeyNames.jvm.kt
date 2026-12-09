package toolkit.appshell.keys

internal actual fun keyName(key: Int): String = java.awt.event.KeyEvent.getKeyText(key)

internal actual val systemIsMac: Boolean = System.getProperty("os.name", "").contains("Mac", ignoreCase = true)
