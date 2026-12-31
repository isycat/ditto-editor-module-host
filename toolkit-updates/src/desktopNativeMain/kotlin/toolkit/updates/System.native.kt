package toolkit.updates

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.shell.Outside
import toolkit.shell.ProgramEnd
import toolkit.shell.UnpackedPrograms
import kotlin.coroutines.CoroutineContext

/**
 * The [single] file whose launcher unpacked this program and runs it, where it is this very program's (of its name, or the
 * one whose directory it runs from, whatever the person called it), as a program started from another inherits what that was
 * told; else the program's own [file], unless it runs from a directory of many: one a single file unpacked, or with
 * libraries beside it, where one file alone is no new version.
 */
internal fun programOf(file: FilePath?, single: String? = environmentOf("TOOLKIT_SINGLE_FILE")): FilePath? {
    if (file == null) return null
    single?.takeIf { it.isNotBlank() }?.let(FilePath::of)?.takeIf { it.name.equals(file.name, ignoreCase = true) || UnpackedPrograms.isOf(file, it) }?.let { return it }
    if (UnpackedPrograms.isUnpacked(file)) return null
    val libraries = file.parent?.let { directory -> runCatching { Disk.entries(directory) }.getOrNull() } ?: return null
    return file.takeIf { libraries.none { it.path.name.endsWith(".dll", ignoreCase = true) || Regex(".*\\.so(\\.[0-9.]+)?").matches(it.path.name) } }
}

internal actual fun startForPerson(command: List<String>) {
    Outside.startAnew(command)?.let { throw UpdateFailure(UpdateProblem.NOT_IN_PLACE, it) }
}

internal actual fun endRun(): Nothing = ProgramEnd.now()

/** A native program's launcher sets each of its own anew. */
internal actual fun launcherVariables(): Map<String, String> = emptyMap()

internal actual fun hasNoOwnUpdates(): Boolean = false

internal actual val waiting: CoroutineContext get() = Dispatchers.IO
