package toolkit.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.lwjgl.PointerBuffer
import org.lwjgl.system.MemoryStack
import org.lwjgl.util.nfd.NFDFilterItem
import org.lwjgl.util.nfd.NFDOpenDialogArgs
import org.lwjgl.util.nfd.NFDPickFolderArgs
import org.lwjgl.util.nfd.NFDSaveDialogArgs
import org.lwjgl.util.nfd.NFDWindowHandle
import org.lwjgl.util.nfd.NativeFileDialog.NFD_CANCEL
import org.lwjgl.util.nfd.NativeFileDialog.NFD_FreePath
import org.lwjgl.util.nfd.NativeFileDialog.NFD_GetError
import org.lwjgl.util.nfd.NativeFileDialog.NFD_Init
import org.lwjgl.util.nfd.NativeFileDialog.NFD_OKAY
import org.lwjgl.util.nfd.NativeFileDialog.NFD_OpenDialogMultiple_With
import org.lwjgl.util.nfd.NativeFileDialog.NFD_OpenDialog_With
import org.lwjgl.util.nfd.NativeFileDialog.NFD_PathSet_Free
import org.lwjgl.util.nfd.NativeFileDialog.NFD_PathSet_FreePath
import org.lwjgl.util.nfd.NativeFileDialog.NFD_PathSet_GetCount
import org.lwjgl.util.nfd.NativeFileDialog.NFD_PathSet_GetPath
import org.lwjgl.util.nfd.NativeFileDialog.NFD_PickFolder_With
import org.lwjgl.util.nfd.NativeFileDialog.NFD_Quit
import org.lwjgl.util.nfd.NativeFileDialog.NFD_SaveDialog_With
import org.lwjgl.util.nfd.NativeFileDialog.NFD_WINDOW_HANDLE_TYPE_UNSET
import org.lwjgl.util.nfd.NativeFileDialog.NFD_WINDOW_HANDLE_TYPE_WINDOWS
import toolkit.files.FilePath
import toolkit.files.filePath
import toolkit.files.path
import toolkit.lwjgl.AwtHandles
import toolkit.lwjgl.LwjglSetup
import kotlin.io.path.Path

/**
 * The operating system's own file and directory pickers, as the standalone apps use them (nativefiledialog-extended), so choosing a project never means
 * typing a path: on Windows its common item dialog, with the places down its side, the address bar and search, held
 * in front of the window it was asked from until answered. Each runs off the UI thread, which keeps drawing behind the
 * dialog. The pickers take no title of their own.
 */
actual object SystemFileDialogs : FileDialogs {
    init {
        // LWJGL sizes every thread's stack once, when first touched; the views' GPU needs the size it sets.
        LwjglSetup.ensure()
    }

    @Suppress("UNUSED_PARAMETER")
    actual override suspend fun chooseDirectory(title: String, start: FilePath?): FilePath? = dialog { stack, parent ->
        val out = stack.mallocPointer(1)
        val args = NFDPickFolderArgs.calloc(stack).defaultPath(stack.UTF8Safe(start?.path?.toString())).parentWindow(parent)
        one(NFD_PickFolder_With(out, args), out)
    }

    /** A file to open, filtered to [patterns] such as `*.project`, described as [description]; the dialog knows no project, so [within] is not kept to. */
    @Suppress("UNUSED_PARAMETER")
    actual override suspend fun openFile(title: String, start: FilePath?, patterns: List<String>, description: String, within: FileScope?): FilePath? = dialog { stack, parent ->
        val out = stack.mallocPointer(1)
        val args = NFDOpenDialogArgs.calloc(stack).filterList(filters(stack, patterns, description)).defaultPath(stack.UTF8Safe(start?.path?.toString())).parentWindow(parent)
        one(NFD_OpenDialog_With(out, args), out)
    }

    /** Any number of files to bring in, starting at [start]; none if the person cancels. */
    @Suppress("UNUSED_PARAMETER")
    actual override suspend fun openFiles(title: String, start: FilePath?): List<FilePath> = dialog { stack, parent ->
        val out = stack.mallocPointer(1)
        val args = NFDOpenDialogArgs.calloc(stack).defaultPath(stack.UTF8Safe(start?.path?.toString())).parentWindow(parent)
        val result = NFD_OpenDialogMultiple_With(out, args)
        if (result != NFD_OKAY) return@dialog emptyList<FilePath>().also { failed(result) }
        val set = out.get(0)
        try {
            val count = stack.mallocInt(1).also { NFD_PathSet_GetCount(set, it) }.get(0)
            (0 until count).map { index ->
                val path = stack.mallocPointer(1)
                NFD_PathSet_GetPath(set, index, path)
                Path(path.getStringUTF8(0)).filePath.also { NFD_PathSet_FreePath(path.get(0)) }
            }
        } finally {
            NFD_PathSet_Free(set)
        }
    }

    /** Where to save a file, starting at [suggested]. */
    @Suppress("UNUSED_PARAMETER")
    actual override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String, within: FileScope?): FilePath? = dialog { stack, parent ->
        val out = stack.mallocPointer(1)
        val args = NFDSaveDialogArgs.calloc(stack).filterList(filters(stack, patterns, description))
            .defaultPath(stack.UTF8Safe(suggested.parent?.path?.toString())).defaultName(stack.UTF8Safe(suggested.name))
            .parentWindow(parent)
        one(NFD_SaveDialog_With(out, args), out)
    }

    /**
     * Runs [show] on a thread of its own, the library made ready on it and put away after, as it asks, given the window
     * in front as it was asked, which the dialog stands before.
     */
    private suspend fun <T> dialog(show: (MemoryStack, NFDWindowHandle) -> T): T {
        val front = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
        val handle = front?.let(AwtHandles::of)
        return withContext(Dispatchers.IO) {
            check(NFD_Init() == NFD_OKAY) { "the system's file dialogs did not start: ${NFD_GetError()}" }
            try {
                MemoryStack.stackPush().use { stack ->
                    val parent = NFDWindowHandle.calloc(stack)
                    if (handle != null) parent.set(NFD_WINDOW_HANDLE_TYPE_WINDOWS.toLong(), handle) else parent.type(NFD_WINDOW_HANDLE_TYPE_UNSET.toLong())
                    show(stack, parent)
                }
            } finally {
                NFD_Quit()
            }
        }
    }

    /** The one path a dialog chose into [out]; null where the person cancelled. */
    private fun one(result: Int, out: PointerBuffer): FilePath? {
        if (result != NFD_OKAY) return null.also { failed(result) }
        return Path(out.getStringUTF8(0)).filePath.also { NFD_FreePath(out.get(0)) }
    }

    private fun failed(result: Int) {
        check(result == NFD_CANCEL) { "the system's file dialog failed: ${NFD_GetError()}" }
    }

    /** [patterns] such as `*.project` as the dialog's one filter, named [description]; null where there are none, or one is `*`. */
    private fun filters(stack: MemoryStack, patterns: List<String>, description: String): NFDFilterItem.Buffer? {
        if (patterns.isEmpty() || patterns.any { it == "*" || it == "*.*" }) return null
        val filters = NFDFilterItem.malloc(1, stack)
        filters.get(0).name(stack.UTF8(description)).spec(stack.UTF8(patterns.joinToString(",") { it.removePrefix("*.") }))
        return filters
    }
}
