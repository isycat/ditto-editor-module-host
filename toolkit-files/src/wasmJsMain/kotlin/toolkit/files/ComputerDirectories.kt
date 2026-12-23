@file:OptIn(ExperimentalWasmJsInterop::class)

package toolkit.files

import kotlin.js.Promise

/**
 * A page's files ([base], the origin's own or a program's), and over them the directories of the person's computer they
 * picked, each read and written in place at `/computer/<name>`. A place of their own, so nothing the program keeps for
 * itself is ever written into one. What is picked is kept for later visits ([mounted]), where the browser may ask the
 * person again before the page uses it ([allow]): until then each is listed, and what is in it fails to read.
 *
 * The list of `/` leaves `/computer` out, so what walks the page's own files does not walk whole projects; the list of
 * `/computer` has them.
 */
class ComputerDirectories(val base: FileStore) : FileStore {
    /** The directories picked, by the name each has under [AT]. */
    private val picked = LinkedHashMap<String, DirectoryHandleStore>()
    private var loaded = false

    /** Puts [directory] at `/computer/` and [name], numbered where another is there; the same directory picked again keeps its place. */
    suspend fun mount(name: String, directory: DirectoryHandleStore): FilePath {
        load(again = true)
        val again = picked.entries.firstOrNull { (_, store) -> runCatching { store.pathOf(directory) }.getOrNull()?.names?.isEmpty() == true }?.key
        val plain = name.replace('/', ' ').replace('\\', ' ').replace(":", "").trim().let { if (it.isEmpty() || it == "." || it == "..") "directory" else it }
        val at = again ?: generateSequence(1) { it + 1 }.map { if (it == 1) plain else "$plain $it" }.first { it !in picked }
        picked.remove(at)
        picked[at] = directory
        keep(at, directory)
        return AT.resolve(at)
    }

    /** Where the directories picked are, in this visit and those before, the latest used first. */
    suspend fun mounted(): List<FilePath> {
        load(again = true)
        return picked.keys.reversed().map(AT::resolve)
    }

    /**
     * Has the browser ask the person for the directory [path] is in, where it needs to before the page uses it: called
     * from the click that opens it. Whether the person lets it, always so for the page's own files. A
     * [FileProblem] where the directory is no longer there, or the page never had it.
     */
    suspend fun allow(path: FilePath): Boolean {
        if (!path.startsWith(AT) || path == AT) return true
        if (path.names[1] !in picked) load(again = true)
        val name = path.names[1]
        val directory = picked[name] ?: throw FileProblem(GONE)
        if (!directory.allow()) return false
        picked.remove(name)
        picked[name] = directory
        keep(name, directory)
        return true
    }

    override suspend fun read(file: FilePath): ByteArray = at(file) { it.store.read(it.path) }

    override suspend fun read(file: FilePath, from: Long, length: Int): ByteArray = at(file) { it.store.read(it.path, from, length) }

    override suspend fun write(file: FilePath, bytes: ByteArray) = at(file) { it.store.write(it.path, bytes) }

    override suspend fun writeUnflushed(file: FilePath, bytes: ByteArray) = at(file) { it.store.writeUnflushed(it.path, bytes) }

    /** A directory picked in an earlier visit is one before the browser lets the page look into it. */
    override suspend fun kind(path: FilePath): FileKind? {
        if (!path.startsWith(AT)) return base.kind(path)
        load()
        if (path == AT) return if (picked.isEmpty()) null else FileKind.DIRECTORY
        val place = place(path) ?: return null
        val directory = place.store as DirectoryHandleStore
        if (place.path.names.isNotEmpty()) return directory.kind(place.path)
        return if (!directory.isAllowed() || directory.isThere()) FileKind.DIRECTORY else null
    }

    override suspend fun entries(directory: FilePath): List<FileEntry> {
        if (directory == AT) return mounted().map { FileEntry(it, FileKind.DIRECTORY, 0, 0) }
        return at(directory) { place -> place.store.entries(place.path).map { it.copy(path = place.outside(it.path)) } }
    }

    override suspend fun makeDirectories(directory: FilePath) = at(directory) { it.store.makeDirectories(it.path) }

    /** A directory picked is never deleted itself. */
    override suspend fun delete(path: FilePath) = at(path) { place -> place.within(path).store.delete(place.path) }

    /**
     * Moves as the store both are in does; from one to another each file is written and checked before it is deleted
     * ([moveByCopying]). Of two directories picked one within the other, the outer moves, which sees both paths as they are.
     */
    override suspend fun move(from: FilePath, to: FilePath) = at(from) { source ->
        at(to) { target ->
            source.within(from)
            target.within(to)
            val a = source.store
            val b = target.store
            if (a === b) return@at a.move(source.path, target.path)
            if (a is DirectoryHandleStore && b is DirectoryHandleStore) {
                a.pathOf(b)?.let { return@at a.move(source.path, it.resolve(target.path.text.trimStart('/'))) }
                b.pathOf(a)?.let { return@at b.move(it.resolve(source.path.text.trimStart('/')), target.path) }
            }
            moveByCopying(a, source.path, b, target.path)
        }
    }

    override suspend fun size(file: FilePath): Long? = if (kind(file) != FileKind.FILE) null else at(file) { it.store.size(it.path) }

    override suspend fun modified(path: FilePath): Long? = if (kind(path) == null || path == AT) null else at(path) { it.store.modified(it.path) }

    override suspend fun realPath(path: FilePath): FilePath =
        if (path == AT) path else at(path) { place -> place.outside(place.store.realPath(place.path)) }

    /** Among the page's own files. */
    override suspend fun temporaryDirectory(prefix: String): FilePath = base.temporaryDirectory(prefix)

    override fun appending(file: FilePath): Appending {
        if (!file.startsWith(AT)) return base.appending(file)
        val place = place(file) ?: throw FileProblem(GONE)
        return place.within(file).store.appending(place.path)
    }

    /** A path as its [store] names it, and the [mount] it is under; null for the page's own files. */
    private class Place(val store: FileStore, val path: FilePath, val mount: FilePath?) {
        fun outside(inside: FilePath): FilePath = if (mount == null) inside else mount.resolve(inside.text.trimStart('/'))

        /** This place, unless it is the picked directory itself, which is the person's to move or delete. */
        fun within(path: FilePath): Place = if (mount != null && this.path.names.isEmpty()) throw FileProblem("$path itself can't be moved, replaced or deleted") else this
    }

    /** Where [path], under [AT], is; null where no directory picked is there. */
    private fun place(path: FilePath): Place? {
        val name = path.names.getOrNull(1) ?: return null
        val store = picked[name] ?: return null
        return Place(store, FilePath.of("/" + path.names.drop(2).joinToString("/")), AT.resolve(name))
    }

    private suspend fun <T> at(path: FilePath, work: suspend (Place) -> T): T {
        if (!path.startsWith(AT)) return work(Place(base, path, null))
        load()
        // Never among the page's own files instead: what is saved there would seem to be on the computer.
        return work(place(path) ?: throw FileProblem(GONE))
    }

    /** Takes in what earlier visits, or other tabs, kept. A browser that keeps nothing has this visit's alone. */
    private suspend fun load(again: Boolean = false) {
        if (loaded && !again) return
        val kept = runCatching { keptHandles().answer(AT)?.unsafeCast<JsArray<JsAny>>() }.getOrNull()
        loaded = true
        if (kept != null) for (i in 0 until kept.length) kept[i]!!.let { if (keptName(it) !in picked) picked[keptName(it)] = DirectoryHandleStore(keptHandle(it)) }
    }

    private suspend fun keep(name: String, directory: DirectoryHandleStore) {
        runCatching { keepHandle(name, directory.handle, KEPT).answer(AT) }
    }

    companion object {
        /** The directory the picked ones are in. */
        val AT: FilePath = FilePath.of("/computer")

        /** How many directories are kept for later visits, the latest used. */
        private const val KEPT = 30

        private const val GONE = "The page has no such directory of this computer open: open it from the computer again"
    }
}

// The browser's database of the handles kept, by name, each with when it was last used.
private fun keptHandles(): Promise<JsAny?> = js(
    """new Promise((resolve, reject) => {
        const opening = indexedDB.open('toolkit-files', 1);
        opening.onupgradeneeded = () => opening.result.createObjectStore('directories', { keyPath: 'name' });
        opening.onerror = () => reject(opening.error);
        opening.onsuccess = () => {
            const database = opening.result;
            const all = database.transaction('directories').objectStore('directories').getAll();
            all.onsuccess = () => { database.close(); resolve(all.result.sort((a, b) => a.used - b.used)); };
            all.onerror = () => { database.close(); reject(all.error); };
        };
    })""",
)

private fun keepHandle(name: String, handle: JsAny, most: Int): Promise<JsAny?> = js(
    """new Promise((resolve, reject) => {
        const opening = indexedDB.open('toolkit-files', 1);
        opening.onupgradeneeded = () => opening.result.createObjectStore('directories', { keyPath: 'name' });
        opening.onerror = () => reject(opening.error);
        opening.onsuccess = () => {
            const database = opening.result;
            const change = database.transaction('directories', 'readwrite');
            const store = change.objectStore('directories');
            store.put({ name: name, handle: handle, used: Date.now() });
            const all = store.getAll();
            all.onsuccess = () => { for (const old of all.result.sort((a, b) => b.used - a.used).slice(most)) store.delete(old.name); };
            change.oncomplete = () => { database.close(); resolve(null); };
            change.onerror = change.onabort = () => { database.close(); reject(change.error); };
        };
    })""",
)

private fun keptName(kept: JsAny): String = js("kept.name")

private fun keptHandle(kept: JsAny): JsAny = js("kept.handle")
