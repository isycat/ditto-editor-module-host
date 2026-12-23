@file:OptIn(ExperimentalWasmJsInterop::class)

package toolkit.files

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.js.Promise

/**
 * The files in a directory the browser gave the page a handle on (the File System API's `FileSystemDirectoryHandle`).
 * Paths are absolute from that directory, `/`, and nothing outside it is reached. A file is written to a swap file the
 * browser puts in place as it closes, so readers see the old file or the new one; a write that fails, or a page that goes
 * while it writes, leaves the old file as it was. What changes files runs one call at a time, in the order asked, and
 * once begun is finished though its caller is cancelled.
 */
sealed class HandleFileStore : FileStore {
    /** The handle paths start from. */
    internal abstract suspend fun root(): JsAny

    private val turn = Mutex()

    /** The files being written now, each with its swap file beside it on a computer's disk (`a.txt.crswap`). */
    private val writing = ArrayList<FilePath>()

    /** Runs [work] after the changes asked for before it, to its end. */
    internal suspend fun <T> inTurn(work: suspend () -> T): T = withContext(NonCancellable) { turn.withLock { work() } }

    override suspend fun read(file: FilePath): ByteArray = kotlinBytes(fileBytes(root(), file.inside(), 0.0, -1.0).answer(file)!!)

    override suspend fun read(file: FilePath, from: Long, length: Int): ByteArray =
        kotlinBytes(fileBytes(root(), file.inside(), from.coerceAtLeast(0).toDouble(), length.toDouble()).answer(file)!!)

    override suspend fun write(file: FilePath, bytes: ByteArray) = inTurn { writeNow(file, bytes) }

    internal suspend fun writeNow(file: FilePath, bytes: ByteArray) {
        val array = newBytes(bytes.size)
        for (i in bytes.indices) setByte(array, i, bytes[i])
        writing += file
        try {
            writeWhole(root(), file.inside(), array).answer(file)
        } finally {
            writing -= file
        }
    }

    override suspend fun kind(path: FilePath): FileKind? = when (found(path)?.let(::entryIsDirectory)) {
        null -> null
        true -> FileKind.DIRECTORY
        false -> FileKind.FILE
    }

    /**
     * Files whose name no [FilePath] holds (a `\` in it) are left out: their path would name another file. So are the
     * swap files of what is being written; one a page left as it was closed is listed, for the person to delete.
     */
    override suspend fun entries(directory: FilePath): List<FileEntry> {
        val before = writing.toList()
        val listed = listEntries(root(), directory.inside()).answer(directory)!!.unsafeCast<JsArray<JsAny>>()
        return (0 until listed.length).mapNotNull { i ->
            val entry = listed[i]!!
            val path = directory.resolve(entryName(entry))
            if (path.name != entryName(entry) || path.parentOrRoot() != directory) return@mapNotNull null
            if (path.extension == SWAP && (before + writing).any { it.parentOrRoot() == directory && path.name.startsWith(it.name) }) return@mapNotNull null
            val kind = if (entryIsDirectory(entry)) FileKind.DIRECTORY else FileKind.FILE
            FileEntry(path, kind, entrySize(entry).toLong(), entryModified(entry).toLong())
        }
    }

    override suspend fun makeDirectories(directory: FilePath) = inTurn { makeDirectoriesNow(directory) }

    internal suspend fun makeDirectoriesNow(directory: FilePath) {
        makeDirectory(root(), directory.inside()).answer(directory)
    }

    override suspend fun delete(path: FilePath) = inTurn { deleteNow(path) }

    internal suspend fun deleteNow(path: FilePath) {
        if (path.names.isNotEmpty()) removeEntry(root(), path.inside()).answer(path)
    }

    override suspend fun size(file: FilePath): Long? = found(file)?.takeIf { !entryIsDirectory(it) }?.let { entrySize(it).toLong() }

    override suspend fun modified(path: FilePath): Long? = found(path)?.takeIf { !entryIsDirectory(it) }?.let { entryModified(it).toLong() }

    /**
     * The page cannot wait for a file, so appends gather while one is written and go in the next write, in order; each
     * write is the browser's swap file put in place, so a reader sees whole appends. A failure ends the file.
     */
    override fun appending(file: FilePath): Appending {
        val writer = openAppending(rootNow(), file.text)
        return object : Appending {
            override fun append(text: String) = appendText(writer, text)

            override fun close() = closeAppending(writer)
        }
    }

    /** [root], as a call that can't wait takes it. */
    internal abstract fun rootNow(): Promise<JsAny>

    /** What is at [path], with its size and time; null where nothing is. A [FileProblem] where the browser does not say. */
    private suspend fun found(path: FilePath): JsAny? = lookUp(root(), path.inside()).answer(path)
}

/**
 * The origin's private files in a browser (the Origin Private File System), which a page keeps across visits and no
 * other site reads. Paths are absolute from its root, `/`.
 */
object BrowserFileStore : HandleFileStore() {
    override fun rootNow(): Promise<JsAny> = storageRoot()

    override suspend fun root(): JsAny = storageRoot().await()

    /**
     * The browser moves files alone, so a directory's files are moved one after another into a new one. One move runs at
     * a time in all the origin's tabs, so of two that move the same directory one moves it whole and the other finds none.
     */
    override suspend fun move(from: FilePath, to: FilePath) = inTurn {
        moveEntry(root(), from.inside(), to.inside()).answer(from) ?: throw FileProblem("There is no $from")
        Unit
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
}

/**
 * A directory of the person's computer that they picked in the browser (`showDirectoryPicker`), read and written in
 * place through its [handle]. The browser asks the person before a page writes to it, and again in a later visit
 * ([allow]). The browser shows no links in it, so nothing they lead to is touched, and refuses what it takes for unsafe:
 * a file that is read-only, making anything named `.git`. A page closed while it writes leaves the browser's swap file
 * (`a.txt.crswap`) beside the file, which is as it was.
 */
class DirectoryHandleStore(val handle: JsAny) : HandleFileStore() {
    override fun rootNow(): Promise<JsAny> = resolved(handle)

    override suspend fun root(): JsAny = handle

    /** The directory's own name on the computer. */
    val name: String get() = entryName(handle)

    /**
     * Asks the person to let the page read and write the directory, where the browser needs them to: only within a moment
     * of a click or key. Whether they do; a [FileProblem] where the directory is no longer there.
     */
    suspend fun allow(): Boolean {
        if (allowed(handle).answer(ROOT)?.let(::text) != "granted") return false
        if (!isThere()) throw FileProblem("$name is no longer on this computer")
        return true
    }

    /** Whether the directory is still on the computer; the page must be allowed to look. */
    internal suspend fun isThere(): Boolean = isThere(handle).answer(ROOT).toBoolean()

    /** Whether the page may read and write the directory now, without asking. */
    suspend fun isAllowed(): Boolean = allowedNow(handle).answer(ROOT)?.let(::text) == "granted"

    /** Where [other] lies in this directory: `/` where they are the same, null where it is not within. */
    suspend fun pathOf(other: DirectoryHandleStore): FilePath? =
        within(handle, other.handle).answer(ROOT)?.let { FilePath.of("/" + text(it)) }

    /**
     * Not every browser moves files on the computer, and none a directory, so a file is written whole at [to] and checked, then deleted at [from];
     * a directory's files are all there before any is deleted here ([moveByCopying]). What fails leaves [from] as it was.
     */
    override suspend fun move(from: FilePath, to: FilePath) = inTurn {
        val here = InTurn()
        val source = real(from) ?: throw FileProblem("There is no $from")
        if (source.names.isEmpty() || to.names.isEmpty()) throw FileProblem("$name itself can't be moved or replaced")
        val target = real(to)
        when {
            // The same file or directory, as the computer sees it: only its letters' case can change.
            target?.text == source.text -> if (to.name != source.name) {
                val aside = source.sibling(".${source.name}.${kotlin.random.Random.nextInt().toUInt().toString(36)}")
                moveByCopying(here, source, here, aside)
                try {
                    moveByCopying(here, aside, here, source.sibling(to.name))
                } catch (failure: FileProblem) {
                    throw FileProblem("$from is now $aside: ${failure.message}", failure)
                }
            }
            (target ?: realParent(to)).isIn(source) -> throw FileProblem("$from can't be moved into itself")
            else -> moveByCopying(here, source, here, target ?: to)
        }
    }

    /** [path] with every name as the computer writes it, whose files may tell no case apart. */
    override suspend fun realPath(path: FilePath): FilePath = real(path) ?: throw FileProblem("There is no $path")

    /** A picked directory holds the person's files alone, no temporary ones. */
    override suspend fun temporaryDirectory(prefix: String): FilePath = throw FileProblem("$name keeps no temporary files")

    /** [path] as the computer names it; null where nothing is there. */
    private suspend fun real(path: FilePath): FilePath? = realNames(handle, path.inside()).answer(path)?.let { FilePath.of("/" + text(it)) }

    /** The directory [path] would be made in, as the computer names it: the nearest that is there. */
    private suspend fun realParent(path: FilePath): FilePath {
        var at = path.parentOrRoot()
        while (at.names.isNotEmpty()) at = real(at)?.let { return it } ?: at.parentOrRoot()
        return at
    }

    private fun FilePath.isIn(other: FilePath) = startsWith(other)

    /** This store as [move] uses it, which has its turn already. */
    private inner class InTurn : FileStore by this@DirectoryHandleStore {
        override suspend fun write(file: FilePath, bytes: ByteArray) = writeNow(file, bytes)
        override suspend fun makeDirectories(directory: FilePath) = makeDirectoriesNow(directory)
        override suspend fun delete(path: FilePath) = deleteNow(path)
    }

    private companion object {
        val ROOT = FilePath.of("/")
    }
}

/**
 * Moves the file or directory at [from] in [source] to [to] in [target] where no store moves it in one step: everything
 * is written at [to] and checked first, and only then deleted at [from], each file only if it is still what was copied.
 * A file at [to] is replaced; a directory there must be empty, so no two are mixed. A failure before all is written
 * takes back what was written and leaves [from] as it was.
 */
internal suspend fun moveByCopying(source: FileStore, from: FilePath, target: FileStore, to: FilePath) {
    val there = target.kind(to)
    when (source.kind(from)) {
        null -> throw FileProblem("There is no $from")
        FileKind.FILE -> {
            if (there == FileKind.DIRECTORY) throw FileProblem("$to is a directory")
            val copied = copyChecked(source, from, target, to)
            deleteCopied(source, from, copied, to)
        }
        FileKind.DIRECTORY -> {
            if (there == FileKind.FILE) throw FileProblem("$to is a file")
            if (there == FileKind.DIRECTORY && target.entries(to).isNotEmpty()) throw FileProblem("$to is not empty")
            val inside = source.walk(from)
            fun moved(path: FilePath) = path.relativeTo(from).let { if (it.isEmpty()) to else to.resolve(it) }
            val written = ArrayList<FilePath>()
            val copied = LinkedHashMap<FilePath, Long?>()
            try {
                if (there == null) written += to
                target.makeDirectories(to)
                for (entry in inside) {
                    written += moved(entry.path)
                    if (entry.kind == FileKind.DIRECTORY) target.makeDirectories(moved(entry.path))
                    else copied[entry.path] = copyChecked(source, entry.path, target, moved(entry.path))
                }
            } catch (failure: Throwable) {
                for (path in written.asReversed()) runCatching { target.delete(path) }
                throw failure
            }
            for ((file, modified) in copied) deleteCopied(source, file, modified, moved(file))
            // A directory with something left in it, as a link the browser doesn't show, is not deleted.
            try {
                for (entry in inside.asReversed()) if (entry.kind == FileKind.DIRECTORY) source.delete(entry.path)
                source.delete(from)
            } catch (failure: FileProblem) {
                throw FileProblem("$from is copied to $to, but not all of it could be deleted: ${failure.message}", failure)
            }
        }
    }
}

/** Copies one file and checks the copy's size; when the file copied had last changed. */
private suspend fun copyChecked(source: FileStore, from: FilePath, target: FileStore, to: FilePath): Long? {
    val modified = source.modified(from)
    val bytes = source.read(from)
    target.write(to, bytes)
    if (target.size(to) != bytes.size.toLong()) throw FileProblem("$to was not written whole")
    return modified
}

/** Deletes [file], copied to [copy], unless it changed since: by another program, or by the copy, were they one file. */
private suspend fun deleteCopied(source: FileStore, file: FilePath, copied: Long?, copy: FilePath) {
    if (source.modified(file) != copied) throw FileProblem("$file changed while it was copied to $copy, so it was not deleted")
    source.delete(file)
}

/** The extension Chrome gives the swap file it writes beside a file on the computer. */
private const val SWAP = "crswap"

internal fun FilePath.parentOrRoot(): FilePath = parent ?: FilePath.of("/")

/** The names from the store's root, as the calls below take them. */
private fun FilePath.inside(): String = names.joinToString("/")

/** What the browser answers, null for its null; a [FileProblem] about [path] where it refuses. */
internal suspend fun Promise<JsAny?>.answer(path: FilePath): JsAny? {
    val answer = settled(this).await<JsAny>()
    val refusal = refusalName(answer) ?: return answerValue(answer)
    throw FileProblem(
        when (refusal) {
            "NotFoundError" -> "There is no $path"
            "TypeMismatchError" -> "$path is not what it was taken for: a file, or a directory"
            "NotAllowedError", "SecurityError" -> "The browser doesn't let this page use $path. Open its directory again to allow it"
            "NoModificationAllowedError" -> "$path is in use, or can't be changed"
            "InvalidModificationError" -> "$path is not empty"
            "QuotaExceededError" -> "There is no space left for $path"
            else -> "$path can't be read or written: ${refusalMessage(answer)}"
        },
    )
}

internal fun JsAny?.toBoolean(): Boolean = this != null && truth(this)

private fun truth(value: JsAny): Boolean = js("value === true")

internal fun text(value: JsAny): String = js("String(value)")

private fun settled(promise: Promise<JsAny?>): Promise<JsAny> =
    js("promise.then(value => ({ value: value }), e => ({ name: (e && e.name) || 'Error', message: (e && e.message) || String(e) }))")

private fun refusalName(answer: JsAny): String? = js("answer.name === undefined ? null : answer.name")

private fun refusalMessage(answer: JsAny): String = js("answer.message")

private fun answerValue(answer: JsAny): JsAny? = js("answer.value === undefined ? null : answer.value")

private fun resolved(value: JsAny): Promise<JsAny> = js("Promise.resolve(value)")

private fun storageRoot(): Promise<JsAny> = js("navigator.storage.getDirectory()")

// An appending file: its handle on the way, the text not yet written, whether a write runs, whether it has ended.
private fun openAppending(root: Promise<JsAny>, path: String): JsAny = js(
    """(() => {
        const names = path.split('/').filter(n => n.length > 0);
        const file = names.pop();
        const writer = { pending: '', busy: false, ended: false };
        writer.handle = root.then(async (root) => {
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

// The bytes from [from], [length] of them or all where negative. A file changed between its handle's snapshot and the
// read is read anew: the browser refuses the old snapshot.
private fun fileBytes(root: JsAny, path: String, from: Double, length: Double): Promise<JsAny?> = js(
    """(async () => {
        const names = path.split('/');
        const file = names.pop();
        let at = root;
        for (const name of names) at = await at.getDirectoryHandle(name);
        const handle = await at.getFileHandle(file);
        for (let tried = 1; ; tried++) {
            try {
                const whole = await handle.getFile();
                const part = length < 0 ? whole : whole.slice(from, from + length);
                return new Uint8Array(await part.arrayBuffer());
            } catch (e) { if (tried === 3 || e.name !== 'NotReadableError') throw e; }
        }
    })()""",
)

// A write that fails lets its swap file go, and takes back the empty file made for it to replace.
private fun writeWhole(root: JsAny, path: String, bytes: JsAny): Promise<JsAny?> = js(
    """(async () => {
        const names = path.split('/');
        const file = names.pop();
        let at = root;
        for (const name of names) at = await at.getDirectoryHandle(name, { create: true });
        let handle, made = false;
        try { handle = await at.getFileHandle(file); }
        catch (e) {
            if (e.name !== 'NotFoundError') throw e;
            handle = await at.getFileHandle(file, { create: true });
            made = true;
        }
        let stream = null;
        try {
            stream = await handle.createWritable();
            await stream.write(bytes);
            await stream.close();
        } catch (e) {
            if (stream !== null) await stream.abort().catch(() => {});
            if (made) try { if ((await handle.getFile()).size === 0) await at.removeEntry(file); } catch (_) {}
            throw e;
        }
        return null;
    })()""",
)

private fun lookUp(root: JsAny, path: String): Promise<JsAny?> = js(
    """(async () => {
        const names = path.split('/').filter(n => n.length > 0);
        const name = names.pop();
        const directory = { directory: true, size: 0, modified: 0 };
        if (name === undefined) return directory;
        try {
            let at = root;
            for (const n of names) at = await at.getDirectoryHandle(n);
            let handle;
            try { handle = await at.getFileHandle(name); }
            catch (e) {
                if (e.name !== 'TypeMismatchError') throw e;
                await at.getDirectoryHandle(name);
                return directory;
            }
            const file = await handle.getFile();
            return { directory: false, size: file.size, modified: file.lastModified };
        } catch (e) {
            // Nothing there: no such name, a file where a directory would be, or a name the browser lets no file have.
            if (e.name === 'NotFoundError' || e.name === 'TypeMismatchError' || e.name === 'TypeError') return null;
            throw e;
        }
    })()""",
)

// Some at a time, as each file's size is a question of its own. A file gone meanwhile is left out; one that does not
// say is listed all the same.
private fun listEntries(root: JsAny, path: String): Promise<JsAny?> = js(
    """(async () => {
        let at = root;
        for (const name of path.split('/')) if (name.length > 0) at = await at.getDirectoryHandle(name);
        const list = [];
        let asked = [];
        const answered = async () => { for (const e of await Promise.all(asked)) if (e !== null) list.push(e); asked = []; };
        for await (const [n, h] of at.entries()) {
            if (h.kind === 'file') asked.push(h.getFile().then(
                f => ({ name: n, directory: false, size: f.size, modified: f.lastModified }),
                e => e.name === 'NotFoundError' ? null : { name: n, directory: false, size: 0, modified: 0 }));
            else list.push({ name: n, directory: true, size: 0, modified: 0 });
            if (asked.length === 64) await answered();
        }
        await answered();
        return list;
    })()""",
)

private fun makeDirectory(root: JsAny, path: String): Promise<JsAny?> = js(
    """(async () => {
        let at = root;
        for (const name of path.split('/')) if (name.length > 0) at = await at.getDirectoryHandle(name, { create: true });
        return null;
    })()""",
)

// Never with what a directory holds: one not empty is refused.
private fun removeEntry(root: JsAny, path: String): Promise<JsAny?> = js(
    """(async () => {
        const names = path.split('/');
        const name = names.pop();
        try {
            let at = root;
            for (const n of names) at = await at.getDirectoryHandle(n);
            await at.removeEntry(name);
        } catch (e) { if (e.name !== 'NotFoundError' && e.name !== 'TypeMismatchError') throw e; }
        return null;
    })()""",
)

// True where there was anything of that name to move, else null. A directory's is taken away once all in it has moved.
private fun moveEntry(root: JsAny, path: String, toPath: String): Promise<JsAny?> = js(
    """(() => {
        const move = async (from, name, to, newName) => {
            let handle = null;
            for await (const [n, h] of from.entries()) if (n === name) handle = h;
            if (handle === null) return null;
            if (handle.kind === "file") { await handle.move(to, newName); return true; }
            const made = await to.getDirectoryHandle(newName, { create: true });
            const names = [];
            for await (const n of handle.keys()) names.push(n);
            for (const n of names) await move(handle, n, made, n);
            await from.removeEntry(name);
            return true;
        };
        return navigator.locks.request("toolkit-files move", async () => {
            const names = path.split('/'), toNames = toPath.split('/');
            const name = names.pop(), newName = toNames.pop();
            let from = root, to = root;
            for (const n of names) from = await from.getDirectoryHandle(n);
            for (const n of toNames) to = await to.getDirectoryHandle(n, { create: true });
            return move(from, name, to, newName);
        });
    })()""",
)

// Each name as its directory lists it, where the computer takes another writing of it (case, how accents are written)
// for the same; null where nothing is there.
private fun realNames(root: JsAny, path: String): Promise<JsAny?> = js(
    """(async () => {
        const same = (name) => name.normalize('NFC').toLowerCase();
        const names = path.split('/').filter(n => n.length > 0);
        const real = [];
        let at = root;
        for (let i = 0; i < names.length; i++) {
            const name = names[i];
            let handle;
            try {
                try { handle = await at.getFileHandle(name); }
                catch (e) { if (e.name !== 'TypeMismatchError') throw e; handle = await at.getDirectoryHandle(name); }
            } catch (e) { if (e.name === 'NotFoundError') return null; throw e; }
            let listed = null;
            for await (const n of at.keys()) {
                if (n === name) { listed = n; break; }
                if (same(n) === same(name)) listed = n;
            }
            if (listed === null) throw new Error('the directory does not list it');
            real.push(listed);
            if (i < names.length - 1) { if (handle.kind !== 'directory') return null; at = handle; }
        }
        return real.join('/');
    })()""",
)

// Browsers without permissions to ask for hand over no directory but their own, which needs none.
private fun allowedNow(handle: JsAny): Promise<JsAny?> =
    js("handle.queryPermission ? handle.queryPermission({ mode: 'readwrite' }) : Promise.resolve('granted')")

private fun allowed(handle: JsAny): Promise<JsAny?> = js(
    """(async () => {
        if (!handle.queryPermission) return 'granted';
        const now = await handle.queryPermission({ mode: 'readwrite' });
        return now === 'granted' ? now : handle.requestPermission({ mode: 'readwrite' });
    })()""",
)

private fun isThere(handle: JsAny): Promise<JsAny?> = js(
    """(async () => {
        try { for await (const _ of handle.keys()) break; return true; }
        catch (e) { if (e.name === 'NotFoundError') return false; throw e; }
    })()""",
)

private fun within(directory: JsAny, other: JsAny): Promise<JsAny?> = js("directory.resolve(other).then(names => names === null ? null : names.join('/'))")

private fun entryName(entry: JsAny): String = js("entry.name")

private fun entryIsDirectory(entry: JsAny): Boolean = js("entry.directory")

private fun entrySize(entry: JsAny): Double = js("entry.size")

private fun entryModified(entry: JsAny): Double = js("entry.modified")

private fun kotlinBytes(bytes: JsAny): ByteArray = ByteArray(byteLength(bytes)) { byteAt(bytes, it) }

private fun newBytes(size: Int): JsAny = js("new Uint8Array(size)")

private fun setByte(bytes: JsAny, index: Int, value: Byte): Unit = js("bytes[index] = value")

private fun byteAt(bytes: JsAny, index: Int): Byte = js("bytes[index]")

private fun byteLength(bytes: JsAny): Int = js("bytes.length")
