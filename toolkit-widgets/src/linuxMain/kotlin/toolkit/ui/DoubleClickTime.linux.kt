@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import platform.posix.fclose
import platform.posix.fgets
import platform.posix.fopen
import platform.posix.getenv
import platform.posix.pclose
import platform.posix.popen

/** What the desktop sets, read once as the first double click is judged, and 400 ms (GTK's and Qt's default) where it sets none: a change holds from the next start. */
private val desktopDoubleClickMillis: Long by lazy { fromDesktop() ?: 400L }

internal actual fun systemDoubleClickMillis(): Long = desktopDoubleClickMillis

private fun fromDesktop(): Long? {
    val home = getenv("HOME")?.toKString()
    val config = getenv("XDG_CONFIG_HOME")?.toKString() ?: home?.let { "$it/.config" }
    val desktop = getenv("XDG_CURRENT_DESKTOP")?.toKString().orEmpty().lowercase()
    val kde = config?.let { read("$it/kdeglobals")?.let(DoubleClickSettings::kde) }
    val gtk = config?.let { read("$it/gtk-3.0/settings.ini")?.let(DoubleClickSettings::gtk) }
    if ("kde" in desktop) return kde ?: gtk
    // GNOME's settings and those of the desktops that keep GNOME's own: its own, then GTK's file.
    val schema = when {
        "mate" in desktop -> "org.mate.peripherals-mouse"
        "cinnamon" in desktop -> "org.cinnamon.settings-daemon.peripherals.mouse"
        else -> "org.gnome.desktop.peripherals.mouse"
    }
    return output("gsettings get $schema double-click 2>/dev/null")?.let(DoubleClickSettings::gsettings) ?: gtk ?: kde
}

/** The text of the file at [path], or null where it cannot be read. */
private fun read(path: String): String? {
    val file = fopen(path, "r") ?: return null
    try {
        val text = StringBuilder()
        memScoped {
            val line = allocArray<ByteVar>(LINE)
            while (fgets(line, LINE, file) != null) text.append(line.toKString())
        }
        return text.toString()
    } finally {
        fclose(file)
    }
}

/** What the shell command [command] prints, or null where it cannot start. */
private fun output(command: String): String? {
    val pipe = popen(command, "r") ?: return null
    try {
        val text = StringBuilder()
        memScoped {
            val line = allocArray<ByteVar>(LINE)
            while (fgets(line, LINE, pipe) != null) text.append(line.toKString())
        }
        return text.toString()
    } finally {
        pclose(pipe)
    }
}

private const val LINE = 1024
