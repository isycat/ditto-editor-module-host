@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui

import androidx.compose.ui.util.DesktopNativeMainThread
import kotlinx.cinterop.*
import kotlinx.coroutines.withContext
import platform.windows.*
import toolkit.files.FilePath
import toolkit.files.shown

/**
 * The system's own file dialogs on Windows, the Common Item Dialogs (IFileOpenDialog, IFileSaveDialog), as the JVM
 * program's (nativefiledialog's, which are these dialogs too). Each runs modally on the main thread, owned by the
 * program's window ([owner]), from the event loop's queue ([DesktopNativeMainThread]): never inside the click that asked
 * for it, whose handling the modal loop's own messages would enter again (a click on Open ended the program, 12-13).
 */
actual object SystemFileDialogs : FileDialogs {
    /** The program's window, which each dialog belongs to. */
    var owner: HWND? = null

    /** A file to open; the dialog knows no project, so [within] is not kept to. */
    actual override suspend fun openFile(title: String, start: FilePath?, patterns: List<String>, description: String, within: FileScope?): FilePath? =
        modal(CLSID_FileOpenDialog, IID_IFileOpenDialog, title, start, null, patterns, description, folders = false, many = false).firstOrNull()

    actual override suspend fun openFiles(title: String, start: FilePath?): List<FilePath> =
        modal(CLSID_FileOpenDialog, IID_IFileOpenDialog, title, start, null, emptyList(), "", folders = false, many = true)

    actual override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String, within: FileScope?): FilePath? =
        modal(CLSID_FileSaveDialog, IID_IFileSaveDialog, title, suggested.parent, suggested.name, patterns, description, folders = false, many = false).firstOrNull()

    actual override suspend fun chooseDirectory(title: String, start: FilePath?): FilePath? =
        modal(CLSID_FileOpenDialog, IID_IFileOpenDialog, title, start, null, emptyList(), "", folders = true, many = false).firstOrNull()

    /** [show] from the main thread's queue, as the event loop runs it. */
    private suspend fun modal(
        dialogClass: platform.posix._GUID,
        dialogInterface: platform.posix._GUID,
        title: String,
        directory: FilePath?,
        name: String?,
        patterns: List<String>,
        description: String,
        folders: Boolean,
        many: Boolean,
    ): List<FilePath> = fromMainLoop { show(dialogClass, dialogInterface, title, directory, name, patterns, description, folders, many) }

    /** [block] run from the main thread's queue, as the event loop runs it, never inside the work that asks for it. */
    internal suspend fun <T> fromMainLoop(block: () -> T): T = withContext(DesktopNativeMainThread.dispatcher) { block() }

    /**
     * Shows a Common Item Dialog ([dialogClass], spoken to as IFileDialog, which both kinds begin with), and gives the
     * files or directory chosen, [many] files where it allows them (an open dialog's IFileOpenDialog::GetResults); none
     * where none was.
     */
    private fun show(
        dialogClass: platform.posix._GUID,
        dialogInterface: platform.posix._GUID,
        title: String,
        directory: FilePath?,
        name: String?,
        patterns: List<String>,
        description: String,
        folders: Boolean,
        many: Boolean,
    ): List<FilePath> = memScoped {
        // The dialogs are COM objects of the main thread's apartment; a second call says it is set up already (S_FALSE).
        CoInitializeEx(null, (COINIT_APARTMENTTHREADED or COINIT_DISABLE_OLE1DDE).convert())
        val made = alloc<COpaquePointerVar>()
        if (CoCreateInstance(dialogClass.ptr, null, CLSCTX_INPROC_SERVER.convert(), dialogInterface.ptr, made.ptr) != S_OK) return emptyList()
        val dialog = made.value!!.reinterpret<IFileDialog>()
        val calls = dialog.pointed.lpVtbl!!.pointed
        try {
            calls.SetTitle!!(dialog, title.wcstr.ptr)
            val options = alloc<UIntVar>()
            calls.GetOptions!!(dialog, options.ptr)
            calls.SetOptions!!(dialog, options.value or FOS_FORCEFILESYSTEM.convert<UInt>() or (if (folders) FOS_PICKFOLDERS.convert<UInt>() else 0u) or (if (many) FOS_ALLOWMULTISELECT.convert<UInt>() else 0u))
            // Files of the kinds [patterns] name (`*.note`), described as [description]; a `*` allows any.
            if (patterns.isNotEmpty() && patterns.none { it == "*" || it == "*.*" }) {
                val spec = alloc<COMDLG_FILTERSPEC>()
                spec.pszName = description.ifEmpty { patterns.joinToString(", ") }.wcstr.ptr
                spec.pszSpec = patterns.joinToString(";").wcstr.ptr
                calls.SetFileTypes!!(dialog, 1u, spec.ptr)
                patterns.first().removePrefix("*.").takeIf { it.isNotEmpty() }?.let { calls.SetDefaultExtension!!(dialog, it.wcstr.ptr) }
            }
            directory?.let { item(it) }?.let { folder ->
                calls.SetFolder!!(dialog, folder)
                release(folder)
            }
            name?.let { calls.SetFileName!!(dialog, it.wcstr.ptr) }
            // Cancelled says so (HRESULT_FROM_WIN32(ERROR_CANCELLED)); any other failure chose nothing either.
            if (calls.Show!!(dialog, owner) != S_OK) return emptyList()
            if (many) {
                val open = dialog.reinterpret<IFileOpenDialog>()
                val results = alloc<CPointerVar<IShellItemArray>>()
                if (open.pointed.lpVtbl!!.pointed.GetResults!!(open, results.ptr) != S_OK) return emptyList()
                val array = results.value ?: return emptyList()
                val items = array.pointed.lpVtbl!!.pointed
                try {
                    val count = alloc<UIntVar>()
                    if (items.GetCount!!(array, count.ptr) != S_OK) return emptyList()
                    (0u until count.value).mapNotNull { index ->
                        val item = alloc<CPointerVar<IShellItem>>()
                        if (items.GetItemAt!!(array, index, item.ptr) != S_OK) null else item.value?.let(::pathOf)
                    }
                } finally {
                    items.Release!!(array)
                }
            } else {
                val result = alloc<CPointerVar<IShellItem>>()
                if (calls.GetResult!!(dialog, result.ptr) != S_OK) return emptyList()
                listOfNotNull(result.value?.let(::pathOf))
            }
        } finally {
            calls.Release!!(dialog)
        }
    }

    /** The file system path of [item], which it lets go of; null where it has none. */
    private fun pathOf(item: CPointer<IShellItem>): FilePath? = memScoped {
        try {
            val path = alloc<CPointerVar<WCHARVar>>()
            if (item.pointed.lpVtbl!!.pointed.GetDisplayName!!(item, SIGDN_FILESYSPATH, path.ptr) != S_OK) return null
            val text = path.value?.toKString()
            CoTaskMemFree(path.value)
            text?.let(FilePath::of)
        } finally {
            release(item)
        }
    }

    /** Where a dialog given [directory] opens; null where the shell does not know it, and the dialog opens where it last was. */
    internal fun opensIn(directory: FilePath): FilePath? = memScoped {
        CoInitializeEx(null, (COINIT_APARTMENTTHREADED or COINIT_DISABLE_OLE1DDE).convert())
        item(directory)?.let(::pathOf)
    }

    /** The shell's item for [path], where it names one: the shell reads a path with backslashes alone (EDITOR-36). */
    private fun MemScope.item(path: FilePath): CPointer<IShellItem>? {
        val item = alloc<COpaquePointerVar>()
        if (SHCreateItemFromParsingName(path.shown.wcstr.ptr, null, IID_IShellItem.ptr, item.ptr) != S_OK) return null
        return item.value?.reinterpret()
    }

    private fun release(item: CPointer<IShellItem>) {
        item.pointed.lpVtbl!!.pointed.Release!!(item)
    }
}
