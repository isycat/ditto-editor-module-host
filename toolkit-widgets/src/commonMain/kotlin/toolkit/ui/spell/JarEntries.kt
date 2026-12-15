package toolkit.ui.spell

import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore

/** The names of the entries in the jar (a zip) at [jar]; a [FileProblem] where it cannot be read. */
internal expect suspend fun jarEntryNames(jar: FilePath, files: FileStore): List<String>

/** The entry names a zip's central directory holds, read from the whole of its [bytes]; empty where [bytes] is no zip. */
internal fun zipEntryNames(bytes: ByteArray): List<String> = toolkit.files.ZipEntries.names(bytes)
