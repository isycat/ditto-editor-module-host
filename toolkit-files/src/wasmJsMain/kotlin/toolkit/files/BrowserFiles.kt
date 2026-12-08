@file:OptIn(ExperimentalWasmJsInterop::class)

package toolkit.files

import kotlinx.coroutines.await
import kotlin.js.Promise

/**
 * The origin's private files in a browser (the Origin Private File System), which a page keeps across visits and no
 * other site reads. Paths are absolute from its root, `/`. A file is written to a swap file the browser puts in place
 * as it closes, so readers see the old file or the new one.
 */
object BrowserFileStore : FileStore {
    override suspend fun read(file: FilePath): ByteArray = attempt(file) {
        val handle = fileHandle(directory(file.parentOrRoot(), create = false), file.name, create = false).await<JsAny>()
        val bytes = fileBytes(handle).await<JsAny>()
        ByteArray(byteLength(bytes)) { byteAt(bytes, it) }
    }

    override suspend fun write(file: FilePath, bytes: ByteArray) = attempt(file) {
        val handle = fileHandle(directory(file.parentOrRoot(), create = true), file.name, create = true).await<JsAny>()
        val array = newBytes(bytes.size)
        for (i in bytes.indices) setByte(array, i, bytes[i])
        writeWhole(handle, array).await<JsAny?>()
        Unit
    }

    override suspend fun kind(path: FilePath): FileKind? {
        if (path.names.isEmpty()) return FileKind.DIRECTORY
        val parent = runCatching { directory(path.parentOrRoot(), create = false) }.getOrNull() ?: return null
        return when (kindIn(parent, path.name).await<JsString>().toString()) {
            "file" -> FileKind.FILE
            "directory" -> FileKind.DIRECTORY
            else -> null
        }
    }

    override suspend fun entries(directory: FilePath): List<FileEntry> = attempt(directory) {
        val listed = listEntries(directory(directory, create = false)).await<JsArray<JsAny>>()
        (0 until listed.length).map { i ->
            val entry = listed[i]!!
            val isDirectory = entryIsDirectory(entry)
            FileEntry(
                directory.resolve(entryName(entry)),
                if (isDirectory) FileKind.DIRECTORY else FileKind.FILE,
                entrySize(entry).toLong(),
                entryModified(entry).toLong(),
            )
        }
    }

    override suspend fun makeDirectories(directory: FilePath) = attempt(directory) { directory(directory, create = true); Unit }

    override suspend fun delete(path: FilePath) {
        if (path.names.isEmpty()) return
        val parent = runCatching { directory(path.parentOrRoot(), create = false) }.getOrNull() ?: return
        removeEntry(parent, path.name).await<JsAny?>()
    }

    override suspend fun move(from: FilePath, to: FilePath) = attempt(from) {
        val parent = directory(from.parentOrRoot(), create = false)
        val handle = handleIn(parent, from.name).await<JsAny?>() ?: throw FileProblem("There is no $from")
        moveTo(handle, directory(to.parentOrRoot(), create = true), to.name).await<JsAny?>()
        Unit
    }

    override suspend fun size(file: FilePath): Long? {
        val parent = runCatching { directory(file.parentOrRoot(), create = false) }.getOrNull() ?: return null
        return sizeIn(parent, file.name).await<JsNumber>().toDouble().takeIf { it >= 0 }?.toLong()
    }

    /** The directory handle of [directory], made where [create] says so. */
    private suspend fun directory(directory: FilePath, create: Boolean): JsAny {
        var handle = storageRoot().await<JsAny>()
        for (name in directory.names) handle = directoryHandle(handle, name, create).await<JsAny>()
        return handle
    }

    private fun FilePath.parentOrRoot(): FilePath = parent ?: FilePath.of("/")

    private suspend fun <T> attempt(path: FilePath, work: suspend () -> T): T = try {
        work()
    } catch (failure: FileProblem) {
        throw failure
    } catch (failure: Throwable) {
        throw FileProblem("$path can't be read or written: ${failure.message ?: "the browser refused"}", failure)
    }
}

private fun storageRoot(): Promise<JsAny> = js("navigator.storage.getDirectory()")

private fun directoryHandle(parent: JsAny, name: String, create: Boolean): Promise<JsAny> = js("parent.getDirectoryHandle(name, { create: create })")

private fun fileHandle(parent: JsAny, name: String, create: Boolean): Promise<JsAny> = js("parent.getFileHandle(name, { create: create })")

private fun fileBytes(handle: JsAny): Promise<JsAny> = js("handle.getFile().then(f => f.arrayBuffer()).then(b => new Uint8Array(b))")

private fun writeWhole(handle: JsAny, bytes: JsAny): Promise<JsAny?> =
    js("handle.createWritable().then(w => w.write(bytes).then(() => w.close()))")

private fun kindIn(parent: JsAny, name: String): Promise<JsString> = js(
    """(async () => {
        for await (const [n, h] of parent.entries()) if (n === name) return h.kind;
        return "";
    })()""",
)

private fun listEntries(directory: JsAny): Promise<JsArray<JsAny>> = js(
    """(async () => {
        const list = [];
        for await (const [n, h] of directory.entries()) {
            if (h.kind === "file") { const f = await h.getFile(); list.push({ name: n, directory: false, size: f.size, modified: f.lastModified }); }
            else list.push({ name: n, directory: true, size: 0, modified: 0 });
        }
        return list;
    })()""",
)

private fun handleIn(parent: JsAny, name: String): Promise<JsAny?> = js(
    """(async () => {
        for await (const [n, h] of parent.entries()) if (n === name) return h;
        return null;
    })()""",
)

private fun moveTo(handle: JsAny, parent: JsAny, name: String): Promise<JsAny?> = js("handle.move(parent, name)")

private fun sizeIn(parent: JsAny, name: String): Promise<JsNumber> = js(
    """(async () => {
        for await (const [n, h] of parent.entries()) if (n === name) return h.kind === "file" ? (await h.getFile()).size : -1;
        return -1;
    })()""",
)

private fun removeEntry(parent: JsAny, name: String): Promise<JsAny?> = js("parent.removeEntry(name).catch(e => { if (e.name !== 'NotFoundError') throw e; })")

private fun entryName(entry: JsAny): String = js("entry.name")

private fun entryIsDirectory(entry: JsAny): Boolean = js("entry.directory")

private fun entrySize(entry: JsAny): Double = js("entry.size")

private fun entryModified(entry: JsAny): Double = js("entry.modified")

private fun newBytes(size: Int): JsAny = js("new Uint8Array(size)")

private fun setByte(bytes: JsAny, index: Int, value: Byte): Unit = js("bytes[index] = value")

private fun byteAt(bytes: JsAny, index: Int): Byte = js("bytes[index]")

private fun byteLength(bytes: JsAny): Int = js("bytes.length")
