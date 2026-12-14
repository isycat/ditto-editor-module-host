package toolkit.ui

/**
 * The double-click time out of the text a Linux desktop keeps it in, in milliseconds; null where it names none or none
 * that makes sense. Plain text parsing, so it is tested wherever the tests run.
 */
internal object DoubleClickSettings {
    /** `gsettings get ...double-click`'s answer: "uint32 400", or "400". */
    fun gsettings(answer: String): Long? = answer.trim().substringAfterLast(' ').toLongOrNull()?.takeIf { it > 0 }

    /** GTK's settings.ini: `gtk-double-click-time=400` in its [Settings] group. */
    fun gtk(ini: String): Long? = value(ini, "Settings", "gtk-double-click-time")

    /** KDE's kdeglobals: `DoubleClickInterval=400` in its [KDE] group. */
    fun kde(ini: String): Long? = value(ini, "KDE", "DoubleClickInterval")

    private fun value(ini: String, group: String, key: String): Long? {
        var inGroup = false
        for (raw in ini.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("[")) inGroup = line == "[$group]"
            else if (inGroup && line.startsWith("$key")) {
                val rest = line.removePrefix(key).trimStart()
                if (rest.startsWith("=")) return rest.removePrefix("=").trim().toLongOrNull()?.takeIf { it > 0 }
            }
        }
        return null
    }
}
