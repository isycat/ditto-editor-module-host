package toolkit.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import toolkit.files.Preferences

/**
 * Saving files without being asked, as IntelliJ IDEA does (Preferences ▸ Code): on unless turned off. Unsaved text is
 * written when the window loses the keyboard, when another file or tab comes forward, before a game runs, and after the
 * files have been left alone for [idleSeconds]. A save of this kind writes the file whole as Ctrl+S does but never
 * formats it, and leaves undo as it was.
 */
object AutoSave {
    private val preferences: Preferences? = runCatching { Preferences.shared() }.getOrNull()
    private const val ON_KEY = "ide-auto-save"
    private const val IDLE_KEY = "ide-auto-save-seconds"

    /** The idle waits Preferences offers, in seconds. */
    val IDLE_CHOICES: List<Int> = listOf(2, 5, 10, 15, 30, 60)

    /** The wait that is kept until another is chosen. */
    const val DEFAULT_IDLE_SECONDS = 15

    /** Whether files save as above. Set, it holds for this run alone, as a test sets it; [choose] keeps the choice. */
    var enabled: Boolean by toolkit.text.processStateOf(preferences?.read(ON_KEY)?.trim() != "false")

    /** How long files are left alone before they are saved. */
    var idleSeconds: Int by toolkit.text.processStateOf(preferences?.read(IDLE_KEY)?.trim()?.toIntOrNull()?.takeIf { it in IDLE_CHOICES } ?: DEFAULT_IDLE_SECONDS)

    /**
     * How the idle wait passes, given its length in milliseconds: real time, which a test replaces with a gate it opens
     * itself, so the wait takes no time and no race hides in it.
     */
    var wait: suspend (millis: Long) -> Unit = { kotlinx.coroutines.delay(it) }

    fun choose(value: Boolean) {
        enabled = value
        preferences?.write(ON_KEY, value.toString())
    }

    fun chooseIdle(seconds: Int) {
        idleSeconds = seconds
        preferences?.write(IDLE_KEY, seconds.toString())
    }
}
