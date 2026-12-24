package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.isycat.compose.ditto.FileBrowser
import com.isycat.compose.ditto.FileKind
import com.isycat.compose.ditto.FileWork
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.files.shown
import toolkit.shell.SystemPlaces

/**
 * The editor's own file picker: the ditto parts' one dialog ([com.isycat.compose.ditto.FilePicker]) that opens files,
 * saves one and chooses a directory, over the computer's files ([PickerDisk]). It is a layer of the window it is asked
 * from, drawn in the window's surface, as the editor's menus and quick search are, never a window of its own. Down its
 * side stand the system's places ([SystemPlaces]: home and its usual directories wherever the system keeps them, the
 * drives, removable and network volumes) and those [places] gives (the open project). Asked to keep to a part of the
 * project ([FileScope]), its side is that directory's tree alone, its path starts there, and nothing above it opens.
 */
class FilePicker(
    private val places: () -> List<FilePlace> = { emptyList() },
    /** The open project's directory for each [FileScope], which a scoped question is kept within. */
    private val roots: (FileScope) -> FilePlace? = { null },
    /** The system's places down its side, beside [places]. */
    private val system: SystemPlaces = SystemPlaces.current,
    /** The path a paste opens: a file copied in the file manager, or text naming one whole; null where the clipboard holds neither. */
    private val pasted: () -> FilePath? = { SystemClipboard.files().firstOrNull() ?: SystemClipboard.text()?.let(PickerDisk::pathOf) },
    /** The icons of the program's own kinds of file, by extension, ahead of the picker's own. */
    private val kinds: Map<String, ImageVector> = emptyMap(),
) : FileDialogs {
    /** What is being asked now, shown while it waits for an answer. */
    private class Asking(val title: String, val work: FileWork, val disk: PickerDisk, val browser: FileBrowser, val name: String) {
        val answer = CompletableDeferred<List<FilePath>>()
    }

    private var asking by mutableStateOf<Asking?>(null)

    /** One question at a time: a second waits for the first to be answered. */
    private val one = Mutex()

    /** Whether it is showing, asking for a file. */
    val showing: Boolean get() = asking != null

    /** Where it stands, for a report: the directory it shows, whether that is still being read, and its rows. */
    val state: String
        get() = asking?.browser?.let { "${it.directory}${if (it.reading) " (being read)" else ""}: ${it.shown.map { e -> e.name }}${it.problem?.let { p -> ", $p" } ?: ""}" } ?: "not showing"

    /** Answers what it is asking as cancelled, as its window closes. */
    fun cancel() {
        asking?.answer?.complete(emptyList())
    }

    override suspend fun openFile(title: String, start: FilePath?, patterns: List<String>, description: String, within: FileScope?): FilePath? =
        ask(title, start, kindsOf(patterns, description), FileWork.Open, scope = within?.let(roots)).firstOrNull()

    override suspend fun openFiles(title: String, start: FilePath?): List<FilePath> = ask(title, start, emptyList(), FileWork.Open, many = true)

    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String, within: FileScope?): FilePath? =
        ask(title, suggested.parent, kindsOf(patterns, description), FileWork.Save, name = suggested.name, scope = within?.let(roots)).firstOrNull()

    override suspend fun chooseDirectory(title: String, start: FilePath?): FilePath? = ask(title, start, emptyList(), FileWork.Directory).firstOrNull()

    /** The one kind of file [patterns] name (`*.png`), called [description]; none where they let every file through. */
    private fun kindsOf(patterns: List<String>, description: String): List<FileKind> =
        if (patterns.isEmpty() || patterns.any { it == "*" || it == "*.*" }) emptyList() else listOf(FileKind(description, patterns.map { it.removePrefix("*") }))

    private suspend fun ask(title: String, start: FilePath?, files: List<FileKind>, work: FileWork, many: Boolean = false, scope: FilePlace? = null, name: String = ""): List<FilePath> = one.withLock {
        val at = withContext(Dispatchers.IO) { PickerDisk.startDirectory(start, scope?.directory) }
        onInterfaceThread {
            val disk = PickerDisk(places, system, pasted, kinds, scope)
            val now = Asking(title, work, disk, FileBrowser(disk, at?.shown, files, many, scope?.directory?.let { Disk.absolute(it).shown }, dittoWords), name)
            asking = now
            try {
                now.answer.await().also { chosen -> chosen.firstOrNull()?.let { PickerDisk.last = if (work == FileWork.Directory) it else it.parent } }
            } finally {
                asking = null
            }
        }
    }

    /** The picker over the window, while it is asking; nothing otherwise. */
    @Composable
    fun Shown() {
        val now = asking ?: return
        Popup(
            popupPositionProvider = WholeWindow,
            onDismissRequest = null,
            properties = PopupProperties(focusable = true),
            // It is modal: what its fields leave reaches nothing behind it, not the window's own keys (undo, save, open).
            onKeyEvent = { true },
        ) {
            EditorTheme {
                com.isycat.compose.ditto.FilePicker(
                    now.title, now.work, now.disk, now.browser, onPick = { chosen -> now.answer.complete(chosen.map(FilePath::of)) }, onCancel = { now.answer.complete(emptyList()) },
                    modifier = Modifier.testTag("file picker"), name = now.name,
                )
            }
        }
    }

    private companion object {
        /** Lies over the whole window it is asked from. */
        val WholeWindow = object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset.Zero
        }
    }
}
