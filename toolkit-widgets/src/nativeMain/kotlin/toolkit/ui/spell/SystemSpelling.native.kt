package toolkit.ui.spell

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import toolkit.files.FilePath

/** The system's own checker, made anew (Windows', macOS', or a Linux desktop's), or null where it has none. */
internal expect fun systemSpellChecker(): SpellChecker?

/**
 * Installs the checker the system's libraries give, once, where none was chosen before ([SpellChecking.use]): loading a
 * library waits on the system, so not on a frame thread. Where the system has none, nothing is installed.
 */
fun SpellChecking.installSystem() = useFirst { runCatching { systemSpellChecker() }.getOrNull() }

private val lock = SynchronizedObject()

/** The projects whose words were read this run. */
private val projects = HashSet<FilePath>()

/**
 * Makes the words of the project at [root] and of its [libraries] right ([ProjectWords]), read once per project per
 * run: reading files waits, so not on a frame thread. The session's views read again after.
 */
suspend fun SpellChecking.learnProject(root: FilePath, libraries: List<FilePath> = emptyList()) {
    if (!synchronized(lock) { projects.add(root) }) return
    installSystem()
    val words = runCatching { ProjectWords.of(root, libraries) }.getOrElse {
        // Not read (the directory went, or cannot be listed): read again when it is next asked for.
        synchronized(lock) { projects.remove(root) }
        return
    }
    addProjectWords(words)
}
