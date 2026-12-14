package toolkit.ui.spell

import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore
import java.util.zip.ZipFile

/** The JVM reads only the jar's directory, through its own zip reader. */
internal actual suspend fun jarEntryNames(jar: FilePath, files: FileStore): List<String> = try {
    ZipFile(jar.text).use { zip -> zip.entries().asSequence().map { it.name }.toList() }
} catch (problem: java.io.IOException) {
    throw FileProblem("can't read $jar", problem)
}
