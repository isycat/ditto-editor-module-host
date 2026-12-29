package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.text.loc

/**
 * A directory the file picker lists down its side, as the open project: [name] beside [icon], opening [directory].
 */
@Stable
class FilePlace(val name: String, val directory: FilePath, val icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Directory)

/**
 * How the windows composed within draw their own file picker for opening and saving files and choosing directories
 * ([FilePicker]): listing [places] down its side, beside the system's own. Each window reads it as it composes
 * ([WindowFileDialogs]): the JVM's (toolkit.ui.host.AppWindow, AppDialog) and a native program's (the frame's windows).
 */
@Stable
class FilesInWindow(
    val places: () -> List<FilePlace> = { emptyList() },
    /** The open project's directory for each [FileScope], which a scoped picker is kept within; null with no project open. */
    val roots: (FileScope) -> FilePlace? = { null },
    /** The icons of the program's own kinds of file, by extension, which its pickers show them with. */
    val kinds: Map<String, androidx.compose.ui.graphics.vector.ImageVector> = emptyMap(),
)

/** How the windows composed within draw their own file picker: every window does, a program says no more than its places; null for the system's dialogs. */
val LocalFilesInWindow = staticCompositionLocalOf<FilesInWindow?> { FilesInWindow() }

/**
 * What the window that [WindowFileDialogs] is composed in says of itself, for [FrontFileDialogs] to ask in the right one.
 */
class FileWindow(
    /** It keeps the program's other windows from input until it closes. */
    val modal: Boolean = false,
    /** Whether the person can see it now: not one made ahead, or hidden. */
    val seen: () -> Boolean = { true },
    /** Brings it to the front, with the keyboard: asked for where the picker opens in it from another window. */
    val raise: () -> Unit = {},
)

/**
 * [content], one window's, with the file dialogs that window uses: [given] where the window's own code made them
 * ([rememberFileDialogs]); otherwise a [FilePicker] drawn over [content] in the window's own surface while one is asked
 * for, or the system's dialogs where [LocalFilesInWindow] is null.
 */
@Composable
fun WindowFileDialogs(given: FileDialogs? = null, content: @Composable () -> Unit) = WindowFileDialogs(given, remember { FileWindow() }, content)

/** [WindowFileDialogs] of a window that says what it is ([window]). */
@Composable
fun WindowFileDialogs(given: FileDialogs?, window: FileWindow, content: @Composable () -> Unit) {
    val dialogs = given ?: rememberFileDialogs()
    FrontFileDialogs.Has(window, dialogs)
    // Its picker lies over the window from outside the content's theme, and has the window's keys all the same.
    DialogsKeepKeys { ProvideFileDialogs(dialogs, content) }
}

/**
 * The file dialogs a window composed here uses: a [FilePicker] of its own, or the system's where [LocalFilesInWindow] is
 * null. For a window whose own code, outside its content, asks for files: given to the window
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
        // The picker is over the content, outside its theme, and blurs it: what it stands on lets it shine through.
        com.isycat.compose.ditto.BehindPopups {
            content()
            (dialogs as? FilePicker)?.Shown()
        }
    }
    // A window closing while its picker asks answers it as cancelled: nothing waits on a picker no longer drawn.
    androidx.compose.runtime.DisposableEffect(dialogs) { onDispose { (dialogs as? FilePicker)?.cancel() } }
}
