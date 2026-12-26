@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.host

import kotlinx.coroutines.Dispatchers
import org.khronos.webgl.Int8Array
import kotlin.coroutines.CoroutineContext
import toolkit.files.BrowserFileStore
import toolkit.files.ComputerDirectories
import toolkit.files.DirectoryHandleStore
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.text.loc
import toolkit.ui.WebBytes

/**
 * A browser's: the origin's private files, and over them the directories of the computer the person picks
 * ([ComputerDirectories]), every call answered later on the page's one thread. A directory's files are those not hidden
 * (no dotfiles); its files are no git checkout. A program with [files] of its own takes picked directories by giving them
 * as `ComputerDirectories(its own)`, or, with its files over a [ComputerDirectories] instead, by naming that in [computer];
 * [mount] and [allow] are then where it learns of one opened.
 */
open class BrowserHost : HostPlatform {
    override val files: FileStore = ComputerDirectories(BrowserFileStore)

    /** The picked directories in [files], each worked in where it is; null where [files] take none, and the frame copies one instead. */
    open val computer: ComputerDirectories? get() = files as? ComputerDirectories

    /** Has [files] read and write [directory], picked by the person and called [name] there, in place; where in [files] it is from now on. */
    open suspend fun mount(name: String, directory: DirectoryHandleStore): FilePath =
        checkNotNull(computer) { "the program's files take no directory of the computer" }.mount(name, directory)

    /** Where the directories picked in this visit and those before are, the latest used first. */
    open suspend fun mounted(): List<FilePath> = computer?.mounted().orEmpty()

    override suspend fun allow(path: FilePath): Boolean = computer?.allow(path) ?: true

    override val opening: CoroutineContext = Dispatchers.Default

    override suspend fun filesOf(directory: FilePath, going: () -> Boolean): List<FilePath> {
        val out = ArrayList<FilePath>()
        suspend fun walk(at: FilePath) {
            for (entry in files.entries(at).sortedBy { it.path.name }) {
                if (!going()) return
                if (entry.path.name.startsWith('.')) continue
                if (entry.kind == FileKind.DIRECTORY) walk(entry.path) else out += entry.path
            }
        }
        walk(directory)
        return out.sortedBy { it.relativeTo(directory) }
    }

    /** A browser has no file manager to show a file in. */
    override val hasFileManager: Boolean get() = false

    /** The person closes the page; it cannot close itself. */
    override val quits: Boolean get() = false

    override fun reveal(file: FilePath, failed: (String) -> Unit) = failed("A browser has no file manager to show {file} in".loc("file" to file.name))

    override val downloads: Boolean get() = true

    /** The browser's own download: it puts the file where the person's downloads go, or asks them where, and says so itself. */
    override suspend fun download(name: String, bytes: ByteArray) = startDownload(name, WebBytes.page(bytes))

    override fun documentsDirectory(): FilePath = FilePath.of("/")

}

actual val systemHost: HostPlatform = BrowserHost()

// The address goes once any browser has long begun to read it: none says when it has.
private fun startDownload(name: String, bytes: Int8Array): Unit = js(
    """{
        const address = URL.createObjectURL(new Blob([bytes], { type: 'application/octet-stream' }));
        const link = document.createElement('a');
        link.href = address;
        link.download = name;
        link.style.display = 'none';
        document.body.appendChild(link);
        link.click();
        link.remove();
        setTimeout(() => URL.revokeObjectURL(address), 60000);
    }""",
)

/** A browser runs a page's code on one thread: nothing to hold. */
internal actual inline fun <T> locked(lock: Any, work: () -> T): T = work()
