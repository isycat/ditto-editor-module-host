package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import java.nio.file.Path

/**
 * Where a window asks which file to open or save to, or which directory to use. The editor's windows ask all three through
 * the file picker drawn in the window itself ([FilePicker]); the standalone apps, and everything outside the editor,
 * through the system's own dialogs ([NativeDialogs]).
 */
interface FileDialogs {
    /**
     * A file to open, starting at [start], filtered to [patterns] such as `*.png`, described as [description]; null if
     * cancelled. [within] keeps it to a part of the open project, its content or its source, for what belongs to the
     * project: the editor's picker then shows that directory's tree and nothing above it. The system's dialogs know no
     * project and start at [start].
     */
    suspend fun openFile(title: String, start: Path?, patterns: List<String>, description: String, within: FileScope? = null): Path?

    /** Any number of files to open, starting at [start]; none if cancelled. */
    suspend fun openFiles(title: String, start: Path?): List<Path>

    /**
     * Where to save a file, starting at [suggested]; null if cancelled. [within] keeps it to a part of the open project,
     * as [openFile]'s does, for a file that must be the project's.
     */
    suspend fun saveFile(title: String, suggested: Path, patterns: List<String>, description: String, within: FileScope? = null): Path?

    /** A directory, starting at [start]; null if cancelled. */
    suspend fun chooseDirectory(title: String, start: Path?): Path?
}

/** Which part of the open project a file is chosen within: its content (the assets directory) or its source (game code). */
enum class FileScope { CONTENT, SOURCE }

/** The file dialogs of the window being composed: the system's, unless the window draws its own ([FilesInWindow]). */
val LocalFileDialogs = staticCompositionLocalOf<FileDialogs> { NativeDialogs }

/**
 * A directory the file picker lists down its side, as the open project: [name] beside [icon], opening [directory].
 */
class FilePlace(val name: String, val directory: Path, val icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Directory)

/**
 * That the windows composed within draw their own file picker for opening and saving files and choosing directories ([FilePicker]), listing [places] first
 * down its side, as the editor's do. Each window ([toolkit.ui.host.AppWindow], [toolkit.ui.host.AppDialog]) reads
 * it as it composes ([WindowFileDialogs]); none set, they use the system's dialogs.
 */
class FilesInWindow(
    val places: () -> List<FilePlace> = { emptyList() },
    /** The open project's directory for each [FileScope], which a scoped picker is kept within; null with no project open. */
    val roots: (FileScope) -> FilePlace? = { null },
    /** The icons of the program's own kinds of file, by extension, which its pickers show them with. */
    val kinds: Map<String, androidx.compose.ui.graphics.vector.ImageVector> = emptyMap(),
)

/** Whether, and how, the windows composed within draw their own file picker; null for the system's dialogs. */
val LocalFilesInWindow = staticCompositionLocalOf<FilesInWindow?> { null }

/**
 * [content], one window's, with the file dialogs that window uses: [given] where the window's own code made them
 * ([rememberFileDialogs]); otherwise, where [LocalFilesInWindow] is set, a [FilePicker] drawn over [content] in the
 * window's own surface while one is asked for, or else the system's dialogs.
 */
@Composable
fun WindowFileDialogs(given: FileDialogs? = null, content: @Composable () -> Unit) {
    val dialogs = given ?: rememberFileDialogs()
    ProvideFileDialogs(dialogs, content)
}

/**
 * The file dialogs a window composed here uses: a [FilePicker] of its own where [LocalFilesInWindow] is set, otherwise
 * the system's. For a window whose own code, outside its content, asks for files: given to the window
 * ([toolkit.ui.host.AppWindow]'s `fileDialogs`), its content uses the same.
 */
@Composable
fun rememberFileDialogs(): FileDialogs {
    val inWindow = LocalFilesInWindow.current
    return remember(inWindow) { if (inWindow == null) NativeDialogs else FilePicker(inWindow.places, inWindow.roots, kinds = inWindow.kinds) }
}

/** [content] with [dialogs] as its file dialogs; a [FilePicker] draws over [content] while it asks. */
@Composable
fun ProvideFileDialogs(dialogs: FileDialogs, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalFileDialogs provides dialogs) {
        content()
        (dialogs as? FilePicker)?.Shown()
    }
    // A window closing while its picker asks answers it as cancelled: nothing waits on a picker no longer drawn.
    androidx.compose.runtime.DisposableEffect(dialogs) { onDispose { (dialogs as? FilePicker)?.cancel() } }
}
