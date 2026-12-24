package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.text.loc

/**
 * A directory the file picker lists down its side, as the open project: [name] beside [icon], opening [directory].
 */
class FilePlace(val name: String, val directory: FilePath, val icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Directory)

/**
 * That the windows composed within draw their own file picker for opening and saving files and choosing directories ([FilePicker]), listing [places] first
 * down its side, as the editor's do. Each window reads it as it composes ([WindowFileDialogs]): the JVM's
 * (toolkit.ui.host.AppWindow, AppDialog) and a native program's (the frame's runWindow, which is given it); none set, they
 * use the system's dialogs.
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
 * (toolkit.ui.host.AppWindow's `fileDialogs`), its content uses the same.
 */
@Composable
fun rememberFileDialogs(): FileDialogs {
    val inWindow = LocalFilesInWindow.current
    return remember(inWindow) { if (inWindow == null) SystemFileDialogs else FilePicker(inWindow.places, inWindow.roots, kinds = inWindow.kinds) }
}

/** [content] with [dialogs] as its file dialogs; a [FilePicker] draws over [content] while it asks. */
@Composable
fun ProvideFileDialogs(dialogs: FileDialogs, content: @Composable () -> Unit) {
    val attach: suspend () -> List<BugFile> = remember(dialogs) {
        {
            dialogs.openFiles("Attach files".loc, null).mapNotNull { file ->
                runCatching { BugFile(file.name, Disk.size(file) ?: 0) { Disk.read(file) } }.getOrNull()
            }
        }
    }
    CompositionLocalProvider(LocalFileDialogs provides dialogs, LocalFilesToAttach provides attach) {
        content()
        (dialogs as? FilePicker)?.Shown()
    }
    // A window closing while its picker asks answers it as cancelled: nothing waits on a picker no longer drawn.
    androidx.compose.runtime.DisposableEffect(dialogs) { onDispose { (dialogs as? FilePicker)?.cancel() } }
}
