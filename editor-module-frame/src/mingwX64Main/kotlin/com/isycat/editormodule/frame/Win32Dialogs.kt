@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import com.isycat.editormodule.host.HostDialogs
import kotlinx.cinterop.*
import platform.windows.*
import toolkit.files.FilePath

/**
 * The system's own file dialogs on Windows, the Common Item Dialogs (IFileOpenDialog, IFileSaveDialog), as the JVM
 * host's (nativefiledialog's, which are these dialogs too). Each runs modally on the main thread, owned by the
 * program's window ([owner]).
 */
object Win32Dialogs : HostDialogs {
    /** The program's window, which each dialog belongs to. */
    var owner: HWND? = null

    override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? =
        show(CLSID_FileOpenDialog, IID_IFileOpenDialog, title, directory, null, patterns, description, folders = false)

    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? =
        show(CLSID_FileSaveDialog, IID_IFileSaveDialog, title, suggested.parent, suggested.name, patterns, description, folders = false)

    override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? =
        show(CLSID_FileOpenDialog, IID_IFileOpenDialog, title, directory, null, emptyList(), "", folders = true)

    /**
     * Shows a Common Item Dialog ([dialogClass], spoken to as IFileDialog, which both kinds begin with), and gives the
     * file or directory chosen; null where none was.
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
    ): FilePath? = memScoped {
        // The dialogs are COM objects of the main thread's apartment; a second call says it is set up already (S_FALSE).
        CoInitializeEx(null, (COINIT_APARTMENTTHREADED or COINIT_DISABLE_OLE1DDE).convert())
        val made = alloc<COpaquePointerVar>()
        if (CoCreateInstance(dialogClass.ptr, null, CLSCTX_INPROC_SERVER.convert(), dialogInterface.ptr, made.ptr) != S_OK) return null
        val dialog = made.value!!.reinterpret<IFileDialog>()
        val calls = dialog.pointed.lpVtbl!!.pointed
        try {
            calls.SetTitle!!(dialog, title.wcstr.ptr)
            val options = alloc<UIntVar>()
            calls.GetOptions!!(dialog, options.ptr)
            calls.SetOptions!!(dialog, options.value or FOS_FORCEFILESYSTEM.convert<UInt>() or (if (folders) FOS_PICKFOLDERS.convert<UInt>() else 0u))
            // Files of the kinds [patterns] name (`*.note`), described as [description]; a `*` allows any.
            if (patterns.isNotEmpty() && patterns.none { it == "*" || it == "*.*" }) {
                val spec = alloc<COMDLG_FILTERSPEC>()
                spec.pszName = description.ifEmpty { patterns.joinToString(", ") }.wcstr.ptr
                spec.pszSpec = patterns.joinToString(";").wcstr.ptr
                calls.SetFileTypes!!(dialog, 1u, spec.ptr)
                patterns.first().removePrefix("*.").takeIf { it.isNotEmpty() }?.let { calls.SetDefaultExtension!!(dialog, it.wcstr.ptr) }
            }
            directory?.let { item(it.text) }?.let { folder ->
                calls.SetFolder!!(dialog, folder)
                release(folder)
            }
            name?.let { calls.SetFileName!!(dialog, it.wcstr.ptr) }
            // Cancelled says so (HRESULT_FROM_WIN32(ERROR_CANCELLED)); any other failure chose nothing either.
            if (calls.Show!!(dialog, owner) != S_OK) return null
            val result = alloc<CPointerVar<IShellItem>>()
            if (calls.GetResult!!(dialog, result.ptr) != S_OK) return null
            val chosen = result.value ?: return null
            try {
                val path = alloc<CPointerVar<WCHARVar>>()
                if (chosen.pointed.lpVtbl!!.pointed.GetDisplayName!!(chosen, SIGDN_FILESYSPATH, path.ptr) != S_OK) return null
                val text = path.value?.toKString()
                CoTaskMemFree(path.value)
                text?.let(FilePath::of)
            } finally {
                release(chosen.reinterpret())
            }
        } finally {
            calls.Release!!(dialog)
        }
    }

    /** The shell's item for [path], where it names one. */
    private fun MemScope.item(path: String): CPointer<IShellItem>? {
        val item = alloc<COpaquePointerVar>()
        if (SHCreateItemFromParsingName(path.wcstr.ptr, null, IID_IShellItem.ptr, item.ptr) != S_OK) return null
        return item.value?.reinterpret()
    }

    private fun release(item: CPointer<IShellItem>) {
        item.pointed.lpVtbl!!.pointed.Release!!(item)
    }
}
