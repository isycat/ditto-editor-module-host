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

    /**
     * The browser moves files alone, so a directory's files are moved one after another into a new one. One move runs at
     * a time in all the origin's tabs, so of two that move the same directory one moves it whole and the other finds none.
     */
    override suspend fun move(from: FilePath, to: FilePath) = attempt(from) {
        val parent = directory(from.parentOrRoot(), create = false)
        val moved = moveEntry(parent, from.name, directory(to.parentOrRoot(), create = true), to.name).await<JsBoolean>().toBoolean()
        if (!moved) throw FileProblem("There is no $from")
    }

    override suspend fun size(file: FilePath): Long? {
        val parent = runCatching { directory(file.parentOrRoot(), create = false) }.getOrNull() ?: return null
        return sizeIn(parent, file.name).await<JsNumber>().toDouble().takeIf { it >= 0 }?.toLong()
    }

    override suspend fun modified(path: FilePath): Long? {
        if (kind(path) != FileKind.FILE) return null
        return entries(path.parentOrRoot()).firstOrNull { it.path == path }?.modified
    }

    /** The origin's files have no links: a path is its own real one, where something is there. */
    override suspend fun realPath(path: FilePath): FilePath {
        if (kind(path) == null) throw FileProblem("There is no $path")
        return path
    }

    /** Under `/tmp` in the origin's files, which the browser keeps as it keeps the rest. */
    override suspend fun temporaryDirectory(prefix: String): FilePath {
        while (true) {
            val made = FilePath.of("/tmp").resolve(prefix + kotlin.random.Random.nextLong().toULong().toString(36))
            if (kind(made) == null) return made.also { makeDirectories(it) }
        }
    }

    /**
     * The page cannot wait for a file, so appends gather while one is written and go in the next write, in order; each
     * write is the browser's swap file put in place, so a reader sees whole appends. A failure ends the file.
     */
    override fun appending(file: FilePath): Appending {
        val writer = openAppending(file.text)
        return object : Appending {
            override fun append(text: String) = appendText(writer, text)

            override fun close() = closeAppending(writer)
        }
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

// An appending file: its handle on the way, the text not yet written, whether a write runs, whether it has ended.
private fun openAppending(path: String): JsAny = js(
    """(() => {
        const names = path.split('/').filter(n => n.length > 0);
        const file = names.pop();
        const writer = { pending: '', busy: false, ended: false };
        writer.handle = navigator.storage.getDirectory().then(async (root) => {
            let directory = root;
            for (const name of names) directory = await directory.getDirectoryHandle(name, { create: true });
            return directory.getFileHandle(file, { create: true });
        });
        writer.pump = () => {
            if (writer.busy || writer.ended || writer.pending.length === 0) return;
            const text = writer.pending;
            writer.pending = '';
            writer.busy = true;
            writer.handle.then(async (handle) => {
                const size = (await handle.getFile()).size;
                const stream = await handle.createWritable({ keepExistingData: true });
                await stream.write({ type: 'write', position: size, data: text });
                await stream.close();
            }).then(() => { writer.busy = false; writer.pump(); }, () => { writer.ended = true; });
        };
        return writer;
    })()"""
)

private fun appendText(writer: JsAny, text: String): Unit = js("void (writer.ended || writer.closed || (writer.pending += text, writer.pump()))")

// Ends the file once what was appended before it is written.
private fun closeAppending(writer: JsAny): Unit = js("void (writer.closed = true)")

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

// Whether there was anything of that name to move. A directory's is taken away once all in it has moved.
private fun moveEntry(from: JsAny, name: String, to: JsAny, newName: String): Promise<JsBoolean> = js(
    """(() => {
        const move = async (from, name, to, newName) => {
            let handle = null;
            for await (const [n, h] of from.entries()) if (n === name) handle = h;
            if (handle === null) return false;
            if (handle.kind === "file") { await handle.move(to, newName); return true; }
            const made = await to.getDirectoryHandle(newName, { create: true });
            const names = [];
            for await (const n of handle.keys()) names.push(n);
            for (const n of names) await move(handle, n, made, n);
            await from.removeEntry(name);
            return true;
        };
        return navigator.locks.request("toolkit-files move", () => move(from, name, to, newName));
    })()""",
)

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
