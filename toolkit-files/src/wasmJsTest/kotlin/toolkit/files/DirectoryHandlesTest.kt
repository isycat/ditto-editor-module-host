@file:OptIn(ExperimentalWasmJsInterop::class)

package toolkit.files

import kotlinx.coroutines.async
import kotlinx.coroutines.await
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlin.js.Promise
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Directories of the computer, here directories of the origin's files, whose handles a browser gives without a person to pick one. */
class DirectoryHandlesTest {
    private fun path(text: String) = FilePath.of(text)

    private suspend fun FileStore.put(at: String, text: String) = write(path(at), text.encodeToByteArray())

    private suspend fun FileStore.text(at: String) = read(path(at)).decodeToString()

    /** A directory of its own to pick, and the origin's store to look at it from outside with. */
    private suspend fun picked(name: String): Pair<DirectoryHandleStore, FilePath> {
        val at = BrowserFileStore.temporaryDirectory("picked").resolve(name)
        BrowserFileStore.makeDirectories(at)
        return DirectoryHandleStore(directoryAt(at.text.drop(1)).await()) to at
    }

    @Test
    fun filesAreReadAndWrittenInTheDirectoryItselfAndNothingOutsideIt() = runTest {
        val (store, at) = picked("project")
        BrowserFileStore.write(at.sibling("outside.txt"), "outside".encodeToByteArray())
        store.put("/src/Main.kt", "fun main() {}")
        assertEquals("fun main() {}", BrowserFileStore.read(at.resolve("src/Main.kt")).decodeToString())
        BrowserFileStore.write(at.resolve("src/Main.kt"), "changed".encodeToByteArray())
        assertEquals("changed", store.text("/src/Main.kt"))
        assertEquals("ange", store.read(path("/src/Main.kt"), 2, 4).decodeToString())
        assertEquals(listOf("/src"), store.entries(path("/")).map { it.path.text })
        assertEquals(7L, store.size(path("/src/Main.kt")))
        assertTrue(store.modified(path("/src/Main.kt"))!! > 0)
        // A path out of it is one within it (FilePath), and the browser refuses the name itself.
        assertNull(store.kind(path("/../outside.txt")))
        assertNull(store.kind(path("/src/Main.kt/within")))
        assertFailsWith<FileProblem> { store.delete(path("/src")) }
        assertEquals("changed", store.text("/src/Main.kt"), "a directory is not deleted with what it holds")
        assertFailsWith<FileProblem> { store.temporaryDirectory("work") }
        assertEquals("outside", BrowserFileStore.read(at.sibling("outside.txt")).decodeToString())
    }

    @Test
    fun aWriteThatFailsLeavesTheOldFileAndNoEmptyNewOne() = runTest {
        for (step in listOf("createWritable", "write", "close")) {
            val (store, at) = picked("project")
            store.put("/a.txt", "old")
            val failing = DirectoryHandleStore(failing(store.handle, step))
            assertFailsWith<FileProblem> { failing.put("/a.txt", "new") }
            assertEquals("old", store.text("/a.txt"), "failed at $step")
            assertFailsWith<FileProblem> { failing.put("/new.txt", "new") }
            assertEquals(listOf(at.resolve("a.txt")), BrowserFileStore.entries(at).map { it.path }, "failed at $step")
        }
    }

    @Test
    fun writesOfOneFileEndInTheOrderAsked() = runTest {
        val (store) = picked("project")
        val large = ByteArray(300_000) { 1 }
        listOf(large, "last".encodeToByteArray()).map { bytes -> async { store.write(path("/a.txt"), bytes) } }.awaitAll()
        assertEquals("last", store.text("/a.txt"))
    }

    @Test
    fun aMoveKeepsTheOriginalUntilAllIsWritten() = runTest {
        val (store) = picked("project")
        store.put("/a/1.txt", "one")
        store.put("/a/in/2.txt", "two")
        store.makeDirectories(path("/a/empty"))
        val failing = DirectoryHandleStore(failing(store.handle, "write", "2.txt"))
        assertFailsWith<FileProblem> { failing.move(path("/a"), path("/b")) }
        assertEquals("one", store.text("/a/1.txt"))
        assertEquals("two", store.text("/a/in/2.txt"))
        assertNull(store.kind(path("/b")), "what was written is taken back")

        store.move(path("/a"), path("/c/b"))
        assertNull(store.kind(path("/a")))
        assertEquals(listOf("/c/b", "/c/b/1.txt", "/c/b/empty", "/c/b/in", "/c/b/in/2.txt"), store.walk(path("/c")).map { it.path.text })

        store.put("/d/3.txt", "three")
        assertFailsWith<FileProblem>("two directories are not mixed") { store.move(path("/d"), path("/c/b")) }
        assertFailsWith<FileProblem>("not into itself") { store.move(path("/c"), path("/c/b/c")) }
        assertFailsWith<FileProblem> { store.move(path("/d/3.txt"), path("/c")) }
        store.move(path("/d/3.txt"), path("/d/3.txt"))
        assertEquals("three", store.text("/d/3.txt"), "onto itself")
        store.move(path("/d/3.txt"), path("/c/b/1.txt"))
        assertEquals("three", store.text("/c/b/1.txt"), "a file there is replaced")
        assertFailsWith<FileProblem> { store.move(path("/none"), path("/e")) }
    }

    @Test
    fun aComputerThatTellsNoCaseApartLosesNoFileToARename() = runTest {
        val (plain) = picked("project")
        plain.put("/Src/Note.txt", "text")
        val store = DirectoryHandleStore(caseless(plain.handle))
        assertEquals("/Src/Note.txt", store.realPath(path("/src/note.TXT")).text)
        // The same file by another writing of its directory.
        store.move(path("/Src/Note.txt"), path("/src/Note.txt"))
        assertEquals("text", plain.text("/Src/Note.txt"))
        store.move(path("/Src/Note.txt"), path("/Src/note.txt"))
        assertEquals(listOf("/Src/note.txt"), plain.entries(path("/Src")).map { it.path.text })
        assertEquals("text", plain.text("/Src/note.txt"))
        store.move(path("/Src"), path("/src"))
        assertEquals(listOf("/src", "/src/note.txt"), plain.walk(path("/")).map { it.path.text })
        assertFailsWith<FileProblem> { store.move(path("/src"), path("/SRC/in")) }
        assertEquals("text", plain.text("/src/note.txt"))
    }

    /** One file under two paths no store knows for one, as a link or a second mount makes. */
    @Test
    fun aFileMovedOntoItselfByAnotherPathIsNotDeleted() = runTest {
        val (one, at) = picked("project")
        one.put("/a.txt", "text")
        val other = DirectoryHandleStore(directoryAt(at.text.drop(1)).await())
        wait(20).await<JsAny?>()
        assertFailsWith<FileProblem> { moveByCopying(one, path("/a.txt"), other, path("/a.txt")) }
        assertEquals("text", one.text("/a.txt"))
    }

    @Test
    fun aDirectoryPickedIsUnderComputerInThisVisitAndTheNext() = runTest {
        val (store, at) = picked("project")
        store.put("/a.txt", "text")
        val files = ComputerDirectories(BrowserFileStore)
        val name = "project" + at.parent!!.name
        val mounted = files.mount(name, store)
        assertEquals("/computer/$name", mounted.text)
        assertEquals(mounted, files.mount(name, DirectoryHandleStore(directoryAt(at.text.drop(1)).await())), "picked again, it keeps its place")
        val (another) = picked("project")
        assertEquals("/computer/$name 2", files.mount(name, another).text)

        assertEquals("text", files.read(mounted.resolve("a.txt")).decodeToString())
        assertEquals(listOf(mounted.resolve("a.txt")), files.entries(mounted).map { it.path })
        assertTrue(files.entries(path("/")).none { it.path == ComputerDirectories.AT }, "what walks the page's files walks no project")
        assertNull(BrowserFileStore.kind(ComputerDirectories.AT))

        val next = ComputerDirectories(BrowserFileStore)
        assertEquals(FileKind.DIRECTORY, next.kind(mounted))
        assertTrue(next.allow(mounted))
        next.write(mounted.resolve("a.txt"), "saved".encodeToByteArray())
        assertEquals("saved", BrowserFileStore.read(at.resolve("a.txt")).decodeToString())
        assertEquals(mounted, next.mounted().first(), "the latest used first")

        // Not among the page's own files, which would seem to be the computer's.
        val none = path("/computer/none/a.txt")
        assertFailsWith<FileProblem> { next.write(none, byteArrayOf(1)) }
        assertFailsWith<FileProblem> { next.allow(none) }
        assertNull(next.kind(none))
        for (refused in listOf<suspend () -> Unit>({ next.delete(mounted) }, { next.move(mounted, path("/x")) }, { next.move(path("/tmp"), mounted) })) {
            assertFailsWith<FileProblem> { refused() }
        }
        assertEquals("saved", next.read(mounted.resolve("a.txt")).decodeToString())
    }

    @Test
    fun filesMoveBetweenThePageAndADirectoryAndBetweenTwoOneInTheOther() = runTest {
        val (outer, at) = picked("project")
        outer.put("/in/a.txt", "text")
        val inner = DirectoryHandleStore(directoryAt(at.resolve("in").text.drop(1)).await())
        val files = ComputerDirectories(BrowserFileStore)
        val out = files.mount(at.parent!!.name, outer)
        val within = files.mount(at.parent!!.name + "in", inner)
        files.move(within.resolve("a.txt"), out.resolve("in/a.txt"))
        assertEquals("text", outer.text("/in/a.txt"), "the same file")
        files.move(within.resolve("a.txt"), out.resolve("b.txt"))
        assertEquals(listOf("/b.txt", "/in"), outer.walk(path("/")).map { it.path.text })

        val work = files.temporaryDirectory("work").resolve("c.bin")
        val bytes = ByteArray(100_000) { (it % 251).toByte() }
        files.write(work, bytes)
        files.move(work, out.resolve("c.bin"))
        assertContentEquals(bytes, outer.read(path("/c.bin")))
        assertNull(files.kind(work))
    }

    @Test
    fun aDirectoryTheBrowserDoesNotAllowSaysSo() = runTest {
        val (store) = picked("project")
        store.put("/a.txt", "text")
        val denied = DirectoryHandleStore(asking(store.handle, "denied"))
        assertEquals(false, denied.allow())
        val asked = DirectoryHandleStore(asking(store.handle, "granted"))
        assertEquals(false, asked.isAllowed())
        assertEquals(true, asked.allow())
        assertEquals(true, asked.isAllowed())
    }
}

private fun wait(millis: Int): Promise<JsAny?> = js("new Promise(done => setTimeout(() => done(null), millis))")

private fun directoryAt(path: String): Promise<JsAny> = js(
    "(async () => { let at = await navigator.storage.getDirectory(); for (const n of path.split('/')) at = await at.getDirectoryHandle(n); return at; })()",
)

/** [handle] whose files (of the name [only], where given) fail at [step] of being written. */
private fun failing(handle: JsAny, step: String, only: String = ""): JsAny = js(
    """(() => {
        const fail = async () => { throw new DOMException('no space', 'QuotaExceededError'); };
        const bound = (target, key) => typeof target[key] === 'function' ? target[key].bind(target) : target[key];
        const stream = (s) => new Proxy(s, { get: (t, k) => k === step ? fail : bound(t, k) });
        const file = (h) => new Proxy(h, { get: (t, k) => k !== 'createWritable' ? bound(t, k) :
            step === k ? fail : async (...a) => stream(await t.createWritable(...a)) });
        const directory = (h) => new Proxy(h, { get: (t, k) =>
            k === 'getFileHandle' ? async (n, o) => { const f = await t.getFileHandle(n, o); return only === '' || only === n ? file(f) : f; } :
            k === 'getDirectoryHandle' ? async (n, o) => directory(await t.getDirectoryHandle(n, o)) : bound(t, k) });
        return directory(handle);
    })()""",
)

/** [handle] of a computer that takes `a` and `A` for one name, as Windows and macOS do. */
private fun caseless(handle: JsAny): JsAny = js(
    """(() => {
        const bound = (target, key) => typeof target[key] === 'function' ? target[key].bind(target) : target[key];
        const real = async (t, name) => { for await (const n of t.keys()) if (n.toLowerCase() === name.toLowerCase()) return n; return name; };
        const directory = (h) => new Proxy(h, { get: (t, k) =>
            k === 'getFileHandle' ? async (n, o) => t.getFileHandle(await real(t, n), o) :
            k === 'getDirectoryHandle' ? async (n, o) => directory(await t.getDirectoryHandle(await real(t, n), o)) :
            k === 'removeEntry' ? async (n) => t.removeEntry(await real(t, n)) : bound(t, k) });
        return directory(handle);
    })()""",
)

/** [handle] of a later visit: the browser asks, and the person's answer is [answer]. */
private fun asking(handle: JsAny, answer: String): JsAny = js(
    """(() => {
        let state = 'prompt';
        return new Proxy(handle, { get: (t, k) =>
            k === 'queryPermission' ? async () => state :
            k === 'requestPermission' ? async () => state = answer :
            typeof t[k] === 'function' ? t[k].bind(t) : t[k] });
    })()""",
)
