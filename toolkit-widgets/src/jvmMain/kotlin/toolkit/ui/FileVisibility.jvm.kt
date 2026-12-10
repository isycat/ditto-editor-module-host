package toolkit.ui

import kotlinx.coroutines.runBlocking
import toolkit.files.filePath
import java.nio.file.Path

// java.nio.file.Path forms of FileVisibility.Filter, which wait for the files as the JVM's callers always did.

/** Whether a file or directory shows, by its name and git's rules. */
fun FileVisibility.Filter.shows(path: Path, directory: Boolean): Boolean = runBlocking { shows(path.filePath, directory) }

/** Whether an entry of [dir] shows, by its name, git's rules for the directory read once for all of them. */
fun FileVisibility.Filter.within(dir: Path): (name: String, directory: Boolean) -> Boolean = runBlocking { within(dir.filePath) }
