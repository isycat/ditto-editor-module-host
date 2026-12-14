package toolkit.ui.spell

import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import toolkit.files.filePath

/**
 * Installs the checker the system's libraries give, once, where none was chosen before ([SpellChecking.use]): loading a
 * library waits on the system, so not on a frame thread. Where the system has none, nothing is installed.
 */
fun SpellChecking.installSystem() = useFirst(SystemSpell::find)

/** The system's own checker, made anew (Windows', macOS', or a Linux desktop's), or null where it has none. */
fun SpellChecking.systemChecker(): SpellChecker? = SystemSpell.find()

/** The projects whose words were read this run. */
private val projects = ConcurrentHashMap.newKeySet<Path>()

/**
 * Makes the words of the project at [root] and of its [libraries] right ([ProjectWords]), read once per project per
 * run, on the calling thread once the program's first window has drawn ([toolkit.ui.FirstPicture]): reading files
 * waits, so not on a frame thread. The session's views read again after.
 */
fun SpellChecking.learnProject(root: Path, libraries: List<Path> = emptyList()) {
    val key = root.toAbsolutePath().normalize()
    if (!projects.add(key)) return
    // Read once the program's first window has drawn: a project's code is up to 64 MB to read (ProjectWords).
    toolkit.ui.FirstPicture.await()
    installSystem()
    val words = runCatching { kotlinx.coroutines.runBlocking { ProjectWords.of(key.filePath, libraries.map { it.filePath }) } }.getOrElse {
        // Not read (the directory went, or cannot be listed): read again when it is next asked for.
        projects.remove(key)
        return
    }
    addProjectWords(words)
}
