package toolkit.ui.spell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import toolkit.files.Preferences

/**
 * The spell checking of this run: the system's checker, which a backend installs ([use]) where its system has one, and
 * whether the person has it on (Preferences ▸ Code; on unless turned off). With no checker nothing is marked and
 * nothing is said wrong. On the JVM's desktop toolkit-ui finds the system's own checker and reads a project's words
 * (`SpellChecking.installSystem`, `SpellChecking.learnProject`); natively this module's own native code does.
 */
object SpellChecking {
    private val preferences: Preferences? = runCatching { Preferences.shared() }.getOrNull()
    private const val KEY = "spell-check"
    private val lock = SynchronizedObject()

    /** Whether words are marked: on unless the person turned it off. Set, it holds for this run alone; [choose] keeps it. */
    var enabled: Boolean by toolkit.text.processStateOf(preferences?.read(KEY)?.trim() != "false")

    fun choose(value: Boolean) {
        enabled = value
        preferences?.write(KEY, value.toString())
    }

    /** What checks the words, or null where no checker is installed: [enabled] then changes nothing. */
    var session: SpellSession? by toolkit.text.processStateOf(null)
        private set

    /** Whether a checker was chosen this run, the system's or one [use] gave (none included): the system's is then looked for no more. */
    @kotlin.concurrent.Volatile
    var chosen: Boolean = false
        private set

    /** Installs [checker] as this run's, replacing any before it; null leaves none. */
    fun use(checker: SpellChecker?) {
        synchronized(lock) {
            chosen = true
            session = checker?.let(::SpellSession)?.also { if (projectWords.isNotEmpty()) it.addProjectWords(projectWords.toList()) }
        }
    }

    /** Installs [find]'s checker, once, where none was chosen before ([use]); where it finds none, nothing is installed. */
    fun useFirst(find: () -> SpellChecker?) {
        synchronized(lock) {
            if (chosen) return
            chosen = true
            find()?.let { session = SpellSession(it).also { s -> if (projectWords.isNotEmpty()) s.addProjectWords(projectWords.toList()) } }
        }
    }

    /** The words of every project read, given to each session installed after. */
    private val projectWords = HashSet<String>()

    /** Makes [words], a project's own ([ProjectWords]), right from now on, in this session and every one installed after. */
    fun addProjectWords(words: Collection<String>) {
        synchronized(lock) { projectWords.addAll(words) }
        session?.addProjectWords(words)
    }

    /** The session to ask, or null where none is installed or checking is off. */
    val active: SpellSession? get() = if (enabled) session else null
}
