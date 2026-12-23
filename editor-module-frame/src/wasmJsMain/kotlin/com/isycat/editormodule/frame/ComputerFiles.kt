@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.editormodule.host.BrowserHost
import com.isycat.editormodule.host.HostPlatform
import com.isycat.editormodule.host.systemRuns
import kotlinx.browser.document
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.await
import kotlinx.coroutines.withContext
import org.khronos.webgl.Int8Array
import org.w3c.dom.events.Event
import toolkit.files.BrowserFileStore
import toolkit.files.ComputerDirectories
import toolkit.files.DirectoryHandleStore
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.walk
import toolkit.text.loc
import toolkit.ui.WebBytes
import kotlin.js.Promise

/** A file the browser handed over from the person's computer: its [name], and the browser's own handle on its bytes. */
class ComputerFile(val name: String, val handle: JsAny)

/**
 * The person's own files, which a page reaches only as the browser hands them over: picked in the browser's file picker
 * or dropped on the page. Each is kept among the origin's files under its own name, numbered where that name is
 * taken, so nothing kept there is written over; the host then opens it as it opens any of its files. A directory picked
 * is worked in where it is, or copied where the browser lets no page write to the computer ([directories]).
 */
interface ComputerFiles {
    /** The files picked in the browser's file picker, offered those of [patterns] (`*.note`, `*` for any); none where cancelled. */
    suspend fun pick(patterns: List<String>): List<ComputerFile>

    /** Keeps [file] among the origin's files; where it was kept. */
    suspend fun keep(file: ComputerFile): FilePath

    /** What picking a directory gives ([pickDirectory]). */
    val directories: DirectoriesOpen get() = DirectoriesOpen.NOT

    /**
     * The directory picked in the browser's picker, where the program's files have it from now on; null where cancelled.
     * One copied tells [copied] how many of its files are, of how many. A failure says why it can't be opened.
     */
    suspend fun pickDirectory(copied: (done: Int, of: Int) -> Unit = { _, _ -> }): FilePath? = null
}

/** How a page opens a directory of the person's computer. */
enum class DirectoriesOpen {
    /** Its files read and written where they are. */
    IN_PLACE,

    /** Its files copied into the page's own, the computer's left as they are: all most browsers let a page do. */
    COPIED,

    /** Not at all. */
    NOT,
}

/**
 * The browser's own file picker, and the program's files ([HostPlatform.files]) to keep what it hands over in: the
 * origin's private ones, or a program's own kind over them, which is then written as it writes any file.
 */
class BrowserComputerFiles(private val platform: HostPlatform) : ComputerFiles {
    override suspend fun pick(patterns: List<String>): List<ComputerFile> {
        val picked = pickFiles(acceptOf(patterns)).await<JsArray<JsAny>>()
        return (0 until picked.length).map { picked[it]!! }.map { ComputerFile(fileName(it), it) }
    }

    override suspend fun keep(file: ComputerFile): FilePath {
        val path = freePath(file.name) { platform.files.kind(it) == null }
        if ((platform.files as? ComputerDirectories)?.base === BrowserFileStore || platform.files === BrowserFileStore) {
            writeAtRoot(path.name, file.handle).await<JsAny?>()
        } else {
            platform.files.write(path, WebBytes.kotlin(bytesOf(file.handle).await()))
        }
        return path
    }

    /** In place where the browser has a picker that lets a page write, and the program's files take a directory. */
    override val directories: DirectoriesOpen
        get() = if ((platform as? BrowserHost)?.computer != null && picksDirectories()) DirectoriesOpen.IN_PLACE else DirectoriesOpen.COPIED

    override suspend fun pickDirectory(copied: (done: Int, of: Int) -> Unit): FilePath? {
        if (directories == DirectoriesOpen.IN_PLACE) {
            val picked = asked { pickHandle() } ?: return null
            val directory = DirectoryHandleStore(picked)
            return (platform as BrowserHost).mount(directory.name, directory)
        }
        val files = asked { pickDirectoryFiles() }?.unsafeCast<JsArray<JsAny>>() ?: return null
        if (files.length == 0) throw FileProblem("The directory has no files to copy".loc)
        return copyIn((0 until files.length).map { files[it]!! }, copied)
    }

    /** What [pick] answers; null where the person cancelled it. */
    private suspend fun asked(pick: () -> Promise<JsAny?>): JsAny? {
        val answer = settled(pick()).await<JsAny>()
        val why = refusal(answer) ?: return picked(answer)
        throw FileProblem("The browser did not open the directory: {why}".loc("why" to why))
    }

    /**
     * Copies a directory's [files] to `/<its name> (copy)`, numbered where that is taken. They are gathered aside first,
     * in this tab's own directory under [COPYING], and moved there whole, so a copy cut short is never taken for the
     * directory; what tabs that closed left there is deleted.
     */
    internal suspend fun copyIn(files: List<JsAny>, copied: (done: Int, of: Int) -> Unit): FilePath {
        val store = platform.files
        if (store.kind(COPYING) != null) {
            for (left in store.entries(COPYING)) if (!systemRuns.running(left.path.name, null)) runCatching { deleteAll(left.path) }
        }
        val aside = COPYING.resolve(systemRuns.own)
        deleteAll(aside)
        try {
            store.makeDirectories(aside)
            copied(0, files.size)
            for ((i, file) in files.withIndex()) {
                val within = relativePath(file).substringAfter('/')
                val path = aside.resolve(within)
                if (path == aside || !path.startsWith(aside)) throw FileProblem("{file} has a name no copy can have".loc("file" to within))
                val bytes = settled(bytesOf(file)).await<JsAny>()
                refusal(bytes)?.let { why -> throw FileProblem("{file} could not be read: {why}".loc("file" to within, "why" to why)) }
                store.write(path, WebBytes.kotlin(picked(bytes)!!.unsafeCast<Int8Array>()))
                copied(i + 1, files.size)
            }
            val name = "{directory} (copy)".loc("directory" to relativePath(files.first()).substringBefore('/'))
            val to = freePath(name, extension = false) { store.kind(it) == null }
            withContext(NonCancellable) { store.move(aside, to) }
            return to
        } finally {
            withContext(NonCancellable) { runCatching { deleteAll(aside) } }
        }
    }

    private suspend fun deleteAll(directory: FilePath) {
        val files = platform.files
        if (files.kind(directory) == null) return
        for (entry in files.walk(directory).asReversed()) files.delete(entry.path)
        files.delete(directory)
    }

    private companion object {
        /** Where directories being copied are gathered: hidden, as every dotfile, from what lists the page's files. */
        val COPYING = FilePath.of("/.copying")
    }
}

/** What a file input accepts for [patterns]: `.note,.txt`, or nothing, so any file, where one of them is `*`. */
internal fun acceptOf(patterns: List<String>): String =
    if (patterns.any(::isAny)) "" else patterns.joinToString(",") { it.removePrefix("*") }

/** Whether [name] is a file of one of [patterns] (`*.note`, or `*` for any). */
internal fun matches(name: String, patterns: List<String>): Boolean =
    patterns.any { isAny(it) || name.endsWith(it.removePrefix("*"), ignoreCase = true) }

private fun isAny(pattern: String) = pattern == "*" || pattern == "*.*"

/** `/name`, or `/name 2.ext`, `/name 3.ext` and on (`/name.ext 2` for a name with no [extension], a directory's), the first that [free] says is free. */
internal suspend fun freePath(name: String, extension: Boolean = true, free: suspend (FilePath) -> Boolean): FilePath {
    val dot = name.lastIndexOf('.').takeIf { it > 0 && extension } ?: name.length
    val stem = name.substring(0, dot)
    val ending = name.substring(dot)
    return generateSequence(1) { it + 1 }
        .map { number -> FilePath.of("/" + if (number == 1) name else "$stem $number$ending") }
        .first { free(it) }
}

/**
 * Files dragged over the page from the computer: [over] while they are, and [onDrop] given them as they are dropped. The
 * browser opens a file dropped on a page in its place; the page takes every such drop, so it never does.
 */
class PageDrops(private val onDrop: (List<ComputerFile>) -> Unit) {
    /** Whether files are being dragged over the page now. */
    var over: Boolean by mutableStateOf(false)
        private set

    // Entering and leaving come for each element the drag crosses; the drag is over the page while more entered than left.
    private var depth = 0

    /** Listens to the page's drags until the returned call stops it. */
    fun listen(): () -> Unit {
        val handlers = mapOf<String, (Event) -> Unit>(
            "dragenter" to { event -> if (carriesFiles(event)) step(event, depth + 1) },
            "dragover" to { event -> if (carriesFiles(event)) event.preventDefault().also { showCopy(event) } },
            "dragleave" to { event -> if (carriesFiles(event)) step(event, depth - 1) },
            "drop" to { event ->
                if (carriesFiles(event)) {
                    step(event, 0)
                    val files = droppedFiles(event)
                    onDrop((0 until files.length).map { files[it]!! }.map { ComputerFile(fileName(it), it) })
                }
            },
        )
        handlers.forEach { (type, handler) -> document.addEventListener(type, handler, true) }
        return { handlers.forEach { (type, handler) -> document.removeEventListener(type, handler, true) } }
    }

    private fun step(event: Event, to: Int) {
        event.preventDefault()
        depth = to.coerceAtLeast(0)
        over = depth > 0
    }
}

private fun carriesFiles(event: Event): Boolean = js("event.dataTransfer != null && Array.from(event.dataTransfer.types).includes('Files')")

private fun showCopy(event: Event): Unit = js("{ event.dataTransfer.dropEffect = 'copy'; }")

private fun droppedFiles(event: Event): JsArray<JsAny> = js("Array.from(event.dataTransfer.files)")

private fun fileName(file: JsAny): String = js("file.name")

private fun pickFiles(accept: String): Promise<JsArray<JsAny>> = js(
    """new Promise((resolve) => {
        const input = document.createElement('input');
        input.type = 'file';
        if (accept) input.accept = accept;
        input.style.display = 'none';
        document.body.appendChild(input);
        const done = (files) => { input.remove(); resolve(files); };
        input.addEventListener('change', () => done(input.files ? Array.from(input.files) : []));
        input.addEventListener('cancel', () => done([]));
        input.click();
    })""",
)

// The browser copies the file into the origin's files itself, never byte by byte through the program.
private fun writeAtRoot(name: String, file: JsAny): Promise<JsAny?> = js(
    """navigator.storage.getDirectory()
        .then((root) => root.getFileHandle(name, { create: true }))
        .then((handle) => handle.createWritable())
        .then((stream) => stream.write(file).then(() => stream.close()))""",
)

// Whether the browser lets a page write into a directory the person picks.
private fun picksDirectories(): Boolean = js("typeof window.showDirectoryPicker === 'function'")

private fun pickHandle(): Promise<JsAny?> =
    js("window.showDirectoryPicker({ mode: 'readwrite' }).catch(e => { if (e.name === 'AbortError') return null; throw e; })")

private fun pickDirectoryFiles(): Promise<JsAny?> = js(
    """new Promise((resolve) => {
        const input = document.createElement('input');
        input.type = 'file';
        input.webkitdirectory = true;
        input.style.display = 'none';
        document.body.appendChild(input);
        const done = (files) => { input.remove(); resolve(files); };
        input.addEventListener('change', () => done(input.files ? Array.from(input.files) : []));
        input.addEventListener('cancel', () => done(null));
        input.click();
    })""",
)

// `<directory>/<path in it>`, as the browser names a file of a directory picked.
private fun relativePath(file: JsAny): String = js("file.webkitRelativePath || file.name")

// What [promise] came to, a failure told as an answer: the browser's own errors cross into Kotlin without their words.
private fun settled(promise: Promise<JsAny?>): Promise<JsAny> =
    js("promise.then(value => ({ value: value }), e => ({ why: (e && e.message) || String(e) }))")

private fun refusal(answer: JsAny): String? = js("answer.why === undefined ? null : answer.why")

private fun picked(answer: JsAny): JsAny? = js("answer.value === undefined ? null : answer.value")

private fun bytesOf(file: JsAny): Promise<Int8Array> = js("file.arrayBuffer().then(b => new Int8Array(b))")
