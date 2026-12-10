package toolkit.files

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path

// java.nio.file.Path forms of GitIgnore, which wait for the files as the JVM's callers always did.

/** The rules of the work tree holding [dir], or null where it is in none. */
fun GitIgnore.Companion.of(
    dir: Path,
    home: Path? = System.getProperty("user.home")?.let { Path.of(it) },
    environment: (String) -> String? = System::getenv,
): GitIgnore? = runBlocking { of(dir.filePath, home?.filePath, environment) }

/** Whether git ignores [path], a file or, where [directory], a directory. */
fun GitIgnore.ignored(path: Path, directory: Boolean = Files.isDirectory(path)): Boolean = runBlocking { ignored(path.filePath, directory) }

/** What git ignores among [dir]'s entries, with the ignore files read once. */
fun GitIgnore.within(dir: Path): GitIgnore.Within = runBlocking { within(dir.filePath) }
