package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.isycat.compose.ditto.FileKind
import kotlinx.coroutines.delay
import toolkit.files.FilePath
import kotlin.concurrent.Volatile

/**
 * The file dialogs of the window in use, for a program's code that belongs to none, as its Open and Save commands: the
 * picker is drawn in the window that has the keyboard, or had it last, whichever [WindowFileDialogs] is composed in.
 * A window too small for the picker, as a panel's of its own, leaves it to the one used before, which comes to the front.
 *
 * The system's dialogs ([SystemFileDialogs]) are asked only where no window can draw one:
 * - no window is open yet, or none that the person sees, or none that composes [WindowFileDialogs];
 * - a dialog too small for the picker keeps every other window from input;
 * - the window's program asked for the system's ([LocalFilesInWindow] null).
 */
object FrontFileDialogs : FileDialogs {
    override suspend fun openFile(title: String, start: FilePath?, patterns: List<String>, description: String, within: FileScope?): FilePath? =
        front().openFile(title, start, patterns, description, within)

    override suspend fun openFiles(title: String, start: FilePath?): List<FilePath> = front().openFiles(title, start)

    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String, within: FileScope?): FilePath? =
        front().saveFile(title, suggested, patterns, description, within)

    override suspend fun saveAs(title: String, suggested: FilePath, kinds: List<FileKind>, kind: FileKind): FileToSave? = front().saveAs(title, suggested, kinds, kind)

    override suspend fun chooseDirectory(title: String, start: FilePath?): FilePath? = front().chooseDirectory(title, start)

    /** A window open now, with the [dialogs] it uses. */
    private class Open(val window: FileWindow, val dialogs: FileDialogs) {
        /** Whether the picker has room in it. */
        var roomy = true
    }

    /** The windows open now, the one used last at the end. Changed on the interface's thread alone, and never in place. */
    @Volatile
    private var windows: List<Open> = emptyList()

    /** Counts the window composed here as open for as long as it is, asking with [dialogs]. */
    @Composable
    internal fun Has(window: FileWindow, dialogs: FileDialogs) {
        val open = remember(window, dialogs) { Open(window, dialogs) }
        val info = LocalWindowInfo.current
        val focused = info.isWindowFocused
        val scale = LocalDensity.current.density * LocalInterfaceSize.current
        val size = info.containerSize
        SideEffect { open.roomy = size.width >= WIDE * scale && size.height >= HIGH * scale }
        DisposableEffect(open) {
            windows += open
            onDispose { windows -= open }
        }
        LaunchedEffect(open, focused) { if (focused) windows = windows - open + open }
    }

    /** The dialogs to ask with now. */
    private suspend fun front(): FileDialogs = onInterfaceThread {
        var found = found()
        // A small dialog that was just answered, as whether to save, is about to close: the window under it is meant.
        var waited = 0L
        while (found == null && windows.isNotEmpty() && waited < CLOSING) {
            delay(STEP)
            waited += STEP
            found = found()
        }
        if (found != null && found !== windows.lastOrNull { it.window.seen() }) found.window.raise()
        found?.dialogs ?: SystemFileDialogs
    }

    /** The window to ask in: the last used that has room, else the last used; none under a dialog that is in the way. */
    private fun found(): Open? {
        val seen = windows.asReversed().filter { it.window.seen() }
        val dialog = seen.indexOfFirst { it.window.modal }
        val reached = if (dialog < 0) seen else seen.take(dialog + 1)
        return reached.firstOrNull { it.roomy || it.dialogs !is FilePicker } ?: seen.firstOrNull().takeIf { dialog < 0 }
    }

    /** The least room the picker is of use in, at the interface's usual size. */
    private const val WIDE = 560
    private const val HIGH = 400

    /** How long a dialog in the way may take to close, in milliseconds. */
    private const val CLOSING = 500L
    private const val STEP = 10L
}
