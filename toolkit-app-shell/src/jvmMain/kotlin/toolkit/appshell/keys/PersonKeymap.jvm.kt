package toolkit.appshell.keys

internal actual fun learnSystemKeys(keymap: Keymap<*>) {
    Thread({ keymap.learnHeld(toolkit.ui.host.SystemKeys.system) }, "system keys").apply { isDaemon = true }.start()
    val altSpace = KeyChord(KeyCodes.SPACE, alt = true)
    toolkit.ui.CustomTitleBar.keepsWindowMenuKey = { keymap.runs(altSpace) }
}
