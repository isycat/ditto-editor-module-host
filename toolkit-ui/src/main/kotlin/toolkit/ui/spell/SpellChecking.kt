package toolkit.ui.spell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import toolkit.files.Preferences

/**
 * The spell checking of this run: the system's checker, which a backend installs ([use]) where its system has one, and
 * whether the person has it on (Preferences ▸ Code; on unless turned off). With no checker nothing is marked and
 * nothing is said wrong.
 */
object SpellChecking {
    private val preferences: Preferences? = runCatching { Preferences.shared() }.getOrNull()
    private const val KEY = "spell-check"

    /** Whether words are marked: on unless the person turned it off. Set, it holds for this run alone; [choose] keeps it. */
    var enabled: Boolean by toolkit.text.processStateOf(preferences?.read(KEY)?.trim() != "false")

    fun choose(value: Boolean) {
        enabled = value
        preferences?.write(KEY, value.toString())
    }

    /** What checks the words, or null where no checker is installed: [enabled] then changes nothing. */
    var session: SpellSession? by toolkit.text.processStateOf(null)
        private set

    /** Installs [checker] as this run's, replacing any before it; null leaves none. */
    @Synchronized
    fun use(checker: SpellChecker?) {
        systemTried = true
        session = checker?.let(::SpellSession)?.also { if (projectWords.isNotEmpty()) it.addProjectWords(projectWords) }
    }

    @Volatile
    private var systemTried = false

    /**
     * Installs the checker the system's libraries give, once, where none was installed ([use]) before: loading a library
     * waits on the system, so not on a frame thread. Where the system has none, nothing is installed.
     */
    @Synchronized
    fun installSystem() {
        if (systemTried) return
        systemTried = true
        SystemSpell.find()?.let { session = SpellSession(it).also { s -> if (projectWords.isNotEmpty()) s.addProjectWords(projectWords) } }
    }

    private val projects = java.util.concurrent.ConcurrentHashMap.newKeySet<java.nio.file.Path>()

    /**
     * Makes the words of the project at [root] and of its [libraries] right ([ProjectWords]), read once per project per
     * run, on the calling thread once the program's first window has drawn ([toolkit.ui.FirstPicture]): reading files
     * waits, so not on a frame thread. The session's views read again after.
     */
    fun learnProject(root: java.nio.file.Path, libraries: List<java.nio.file.Path> = emptyList()) {
        val key = root.toAbsolutePath().normalize()
        if (!projects.add(key)) return
        // Read once the program's first window has drawn: a project's code is up to 64 MB to read (ProjectWords).
        toolkit.ui.FirstPicture.await()
        installSystem()
        val words = runCatching { ProjectWords.of(key, libraries) }.getOrElse {
            // Not read (the directory went, or cannot be listed): read again when it is next asked for.
            projects.remove(key)
            return
        }
        projectWords.addAll(words)
        session?.addProjectWords(words)
    }

    /** The words of every project read, given to each session installed after. */
    private val projectWords = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** The system's own checker, made anew (Windows', macOS', or a Linux desktop's), or null where it has none. */
    fun systemChecker(): SpellChecker? = SystemSpell.find()

    /** The session to ask, or null where none is installed or checking is off. */
    val active: SpellSession? get() = if (enabled) session else null
}
