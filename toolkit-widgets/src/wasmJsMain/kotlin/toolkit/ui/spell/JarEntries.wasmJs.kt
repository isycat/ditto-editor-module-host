package toolkit.ui.spell

import toolkit.files.FilePath
import toolkit.files.FileStore

/** The jar read whole, its directory found in it. */
internal actual suspend fun jarEntryNames(jar: FilePath, files: FileStore): List<String> = zipEntryNames(files.read(jar))
