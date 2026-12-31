@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.isycat.editormodule.Carried
import com.isycat.editormodule.CarryTarget
import com.isycat.editormodule.DropEffect
import com.isycat.editormodule.host.BrowserHost
import com.isycat.editormodule.host.HostPlatform
import com.isycat.editormodule.host.WindowCarry
import com.isycat.editormodule.host.systemRuns
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.await
import kotlinx.coroutines.withContext
import org.khronos.webgl.Int8Array
import org.w3c.dom.events.Event
import toolkit.files.BrowserFileStore
import toolkit.files.ComputerDirectories
import toolkit.files.DirectoryHandleStore
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.walk
import toolkit.text.loc
import toolkit.ui.BugFile
import toolkit.ui.WebBytes
import kotlin.js.Promise

/** A file the browser handed over from the person's computer: its [name], and the browser's own handle on its bytes. */
class ComputerFile(val name: String, val handle: JsAny)

/** A directory the browser handed over as it was dropped: its [name], and the browser's own entry for it. */
class ComputerDirectory(val name: String, val entry: JsAny)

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

    /** Keeps [file] in [directory], one of the origin's ([directoryFor]), as [keep] does at its root; where it was kept. */
    suspend fun keep(file: ComputerFile, directory: FilePath): FilePath = keep(file)

    /**
     * Where [files] dropped together are kept so that each has its own name, as one that names the others needs: the root
     * of the origin's files, or a new directory called [name] where any of their names is taken there.
     */
    suspend fun directoryFor(files: List<ComputerFile>, name: String): FilePath = FilePath.of("/")

    /** Copies [directory] with all it holds among the origin's files, under its own name marked as a copy; where it was kept. */
    suspend fun keep(directory: ComputerDirectory): FilePath = throw FileProblem("The browser did not open the directory: {why}".loc("why" to directory.name))

    /** Deletes [file], kept a moment ago for something that did not take it, or a directory with all it holds. */
    suspend fun discard(file: FilePath) {}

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

    override suspend fun keep(file: ComputerFile): FilePath = keep(file, ROOT)

    override suspend fun keep(file: ComputerFile, directory: FilePath): FilePath {
        val files = platform.files
        val path = directory.resolve(freePath(file.name) { files.kind(directory.resolve(it.name)) == null }.name)
        try {
            if (directory != ROOT) files.makeDirectories(directory)
            if ((files as? ComputerDirectories)?.base === BrowserFileStore || files === BrowserFileStore) {
                read(file.name, writeAt(path.text, file.handle))
            } else {
                files.write(path, WebBytes.kotlin(read(file.name, bytesOf(file.handle))!!.unsafeCast<Int8Array>()))
            }
        } catch (failure: Throwable) {
            // The browser makes the file before it reads the one handed over, as a directory dropped, which it can't.
            withContext(NonCancellable) { runCatching { discard(path) } }
            throw failure
        }
        return path
    }

    override suspend fun directoryFor(files: List<ComputerFile>, name: String): FilePath =
        if (files.all { platform.files.kind(ROOT.resolve(it.name)) == null }) ROOT
        else freePath(name, extension = false) { platform.files.kind(it) == null }

    override suspend fun discard(file: FilePath) {
        val files = platform.files
        when (files.kind(file)) {
            FileKind.DIRECTORY -> deleteAll(file)
            FileKind.FILE -> files.delete(file)
            null -> {}
        }
        val directory = file.parent ?: return
        if (directory != ROOT && files.kind(directory) != null && files.entries(directory).isEmpty()) files.delete(directory)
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

    override suspend fun keep(directory: ComputerDirectory): FilePath {
        val found = asked { filesWithin(directory.entry) }!!.unsafeCast<JsArray<JsAny>>()
        if (found.length > 0) return copyIn((0 until found.length).map { found[it]!! }) { _, _ -> }
        return freePath(copyName(directory.name), extension = false) { platform.files.kind(it) == null }.also { platform.files.makeDirectories(it) }
    }

    private fun copyName(directory: String) = "{directory} (copy)".loc("directory" to directory)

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
                store.write(path, WebBytes.kotlin(read(within, bytesOf(file))!!.unsafeCast<Int8Array>()))
                copied(i + 1, files.size)
            }
            val name = copyName(relativePath(files.first()).substringBefore('/'))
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
        val ROOT = FilePath.of("/")

        /** Where directories being copied are gathered: hidden, as every dotfile, from what lists the page's files. */
        val COPYING = FilePath.of("/.copying")
    }
}

/** What [reading] the computer's file [name] gives; a [FileProblem] with the browser's words where it can't be read. */
private suspend fun read(name: String, reading: Promise<JsAny?>): JsAny? {
    val answer = settled(reading).await<JsAny>()
    refusal(answer)?.let { why -> throw FileProblem("{file} could not be read: {why}".loc("file" to name, "why" to why)) }
    return picked(answer)
}

/**
 * The files picked in the browser's file picker to go with feedback, read at once, as the browser reads none while
 * something waits for it. One too large for any report is not read: it is said to be, and stays behind.
 */
internal suspend fun filesToAttach(): List<BugFile> {
    val picked = pickFiles("", several = true).await<JsArray<JsAny>>()
    return (0 until picked.length).map { picked[it]!! }.map { handle ->
        val size = fileSize(handle).toLong()
        val bytes = if (size > MOST_ATTACHED) null else runCatching { WebBytes.kotlin(read(fileName(handle), bytesOf(handle))!!.unsafeCast<Int8Array>()) }
        BugFile(fileName(handle), size) { bytes?.getOrThrow() ?: throw FileProblem("too big to send".loc) }
    }
}

private fun fileSize(file: JsAny): Double = js("file.size")

/** The most of one file that is read to go with feedback: over what a report may hold together. */
private const val MOST_ATTACHED = 64L * 1024 * 1024

/** What a file input accepts for [patterns]: `.note,.txt`, or nothing, so any file, where one of them is `*`. */
internal fun acceptOf(patterns: List<String>): String =
    if (patterns.any(::isAny)) "" else patterns.joinToString(",") { it.removePrefix("*") }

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

/** What was let go over the page, before any of it is kept among the origin's files. */
internal class PageLetGo(val files: List<ComputerFile>, val directories: List<ComputerDirectory>, val text: String?)

/**
 * Files dragged over the page from the computer: [over] while they are, and [onDrop] given them as they are dropped. The
 * browser opens a file dropped on a page in its place; the page takes every such drop, so it never does.
 */
class PageDrops internal constructor(
    /** What hears where they are, and has selected text too; null while nothing but [onDrop] is to. */
    private val carry: () -> WindowCarry?,
    /** What was let go over a target of its own, in place of [onDrop]. */
    private val onLetGo: (PageLetGo, target: CarryTarget, at: Offset) -> Unit,
    private val onDrop: (List<ComputerFile>) -> Unit,
) {
    constructor(onDrop: (List<ComputerFile>) -> Unit) : this({ null }, { _, _, _ -> }, onDrop)

    /** Whether files are being dragged over the page now. */
    var over: Boolean by mutableStateOf(false)
        private set

    // Entering and leaving come for each element the drag crosses; the drag is over the page while more entered than left.
    private var depth = 0

    /** Where the interface's canvas stands in the page, as it was last found under the pointer. */
    private var origin = Offset.Zero

    /** What the last move answered: none is let go where that is nothing. */
    private var effect = DropEffect.COPY

    /** Listens to the page's drags until the returned call stops it. */
    fun listen(): () -> Unit {
        val handlers = mapOf<String, (Event) -> Unit>(
            "dragenter" to { event -> if (carries(event)) step(event, depth + 1) },
            "dragover" to { event -> if (carries(event)) moved(event) },
            "dragleave" to { event -> if (carries(event)) step(event, depth - 1) },
            "drop" to { event -> if (carries(event)) dropped(event) },
        )
        handlers.forEach { (type, handler) -> document.addEventListener(type, handler, true) }
        return { handlers.forEach { (type, handler) -> document.removeEventListener(type, handler, true) } }
    }

    /** Files always; text where the page can take it, and not over what the browser itself lets text be dropped in. */
    private fun carries(event: Event): Boolean = carriesFiles(event) || carriesText(event) && carry() != null

    private fun moved(event: Event) {
        event.preventDefault()
        val files = carriesFiles(event)
        val count = fileCount(event)
        val what = if (files) Carried(null, null, List(count) { fileKind(event, it) }.filter { it.isNotEmpty() }, count.takeIf { it > 0 }) else Carried(emptyList(), emptyList(), text = true)
        effect = carry()?.over(what, place(event)) ?: if (files) DropEffect.COPY else DropEffect.NONE
        showEffect(event, effect.name.lowercase())
    }

    private fun dropped(event: Event) {
        val at = place(event)
        // Ends the drag without telling the target that it left.
        event.preventDefault()
        depth = 0
        over = false
        val carry = carry()
        if (carry != null && effect == DropEffect.NONE) return carry.left()
        val target = carry?.letGo()
        val files = droppedFiles(event).let { files -> (0 until files.length).map { files[it]!! }.map { ComputerFile(fileName(it), it) } }
        if (target == null) {
            if (files.isNotEmpty()) onDrop(files)
            return
        }
        // Which of them are directories the browser tells only now, while it hands them over.
        val entries = droppedDirectories(event).let { found -> (0 until found.length).map { found[it]!! } }.map { ComputerDirectory(fileName(it), it) }
        val given = droppedFilesAlone(event).let { alone -> (0 until alone.length).map { alone[it]!! }.map { ComputerFile(fileName(it), it) } }
        val text = if (files.isEmpty()) droppedText(event).takeIf { it.isNotEmpty() } else null
        onLetGo(PageLetGo(given, entries, text), target, at)
    }

    /** Where [event] is on the interface, in its pixels. */
    private fun place(event: Event): Offset {
        canvasUnder(event)?.let { canvas -> origin = Offset(leftOf(canvas).toFloat(), topOf(canvas).toFloat()) }
        return (Offset(pageX(event).toFloat(), pageY(event).toFloat()) - origin) * window.devicePixelRatio.toFloat()
    }

    private fun step(event: Event, to: Int) {
        event.preventDefault()
        depth = to.coerceAtLeast(0)
        over = depth > 0 && carriesFiles(event)
        if (depth == 0) carry()?.left()
    }
}

private fun carriesFiles(event: Event): Boolean = js("event.dataTransfer != null && Array.from(event.dataTransfer.types).includes('Files')")

private fun carriesText(event: Event): Boolean = js(
    """event.dataTransfer != null && Array.from(event.dataTransfer.types).includes('text/plain')
        && !event.composedPath().some((e) => e.isContentEditable || e.tagName === 'INPUT' || e.tagName === 'TEXTAREA')""",
)

private fun fileCount(event: Event): Int = js("Array.from(event.dataTransfer.items).filter((item) => item.kind === 'file').length")

private fun fileKind(event: Event, at: Int): String = js("Array.from(event.dataTransfer.items).filter((item) => item.kind === 'file')[at].type")

// A program that allows no link is shown a copy: with an effect it doesn't allow, the browser would drop nothing.
private fun showEffect(event: Event, effect: String): Unit = js(
    """{
        const allowed = event.dataTransfer.effectAllowed;
        const links = allowed === 'all' || allowed === 'uninitialized' || allowed.toLowerCase().includes('link');
        event.dataTransfer.dropEffect = effect === 'link' && !links ? 'copy' : effect;
    }""",
)

private fun canvasUnder(event: Event): JsAny? = js("event.composedPath().find((e) => e.tagName === 'CANVAS') ?? null")

private fun leftOf(canvas: JsAny): Double = js("canvas.getBoundingClientRect().left")

private fun topOf(canvas: JsAny): Double = js("canvas.getBoundingClientRect().top")

private fun pageX(event: Event): Double = js("event.clientX")

private fun pageY(event: Event): Double = js("event.clientY")

private fun droppedFiles(event: Event): JsArray<JsAny> = js("Array.from(event.dataTransfer.files)")

// The entry of each directory let go; none where the browser tells no entries.
private fun droppedDirectories(event: Event): JsArray<JsAny> = js(
    """Array.from(event.dataTransfer.items).filter((item) => item.kind === 'file')
        .map((item) => item.webkitGetAsEntry ? item.webkitGetAsEntry() : null).filter((entry) => entry && entry.isDirectory)""",
)

private fun droppedFilesAlone(event: Event): JsArray<JsAny> = js(
    """(() => {
        const items = Array.from(event.dataTransfer.items).filter((item) => item.kind === 'file');
        if (items.length === 0) return Array.from(event.dataTransfer.files);
        return items.filter((item) => !(item.webkitGetAsEntry && item.webkitGetAsEntry()?.isDirectory)).map((item) => item.getAsFile()).filter((file) => file);
    })()""",
)

private fun droppedText(event: Event): String = js("event.dataTransfer.getData('text/plain')")

// Every file in a directory's entry, each named by its path from there as the browser's own directory picker names it.
private fun filesWithin(entry: JsAny): Promise<JsAny?> = js(
    """(async () => {
        const found = [];
        const read = async (directory, path) => {
            const reader = directory.createReader();
            for (;;) {
                // It gives a hundred or so at a time, and none once it is through.
                const some = await new Promise((resolve, reject) => reader.readEntries(resolve, reject));
                if (some.length === 0) return;
                for (const each of some) {
                    const name = path + '/' + each.name;
                    if (each.isDirectory) await read(each, name);
                    else {
                        const file = await new Promise((resolve, reject) => each.file(resolve, reject));
                        Object.defineProperty(file, 'webkitRelativePath', { value: name });
                        found.push(file);
                    }
                }
            }
        };
        await read(entry, entry.name);
        return found;
    })()""",
)

private fun fileName(file: JsAny): String = js("file.name")

private fun pickFiles(accept: String, several: Boolean = false): Promise<JsArray<JsAny>> = js(
    """new Promise((resolve) => {
        const input = document.createElement('input');
        input.type = 'file';
        input.multiple = several;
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
private fun writeAt(path: String, file: JsAny): Promise<JsAny?> = js(
    """(async () => {
        const names = path.split('/').filter((name) => name.length > 0);
        const name = names.pop();
        let directory = await navigator.storage.getDirectory();
        for (const each of names) directory = await directory.getDirectoryHandle(each);
        const stream = await (await directory.getFileHandle(name, { create: true })).createWritable();
        try {
            await stream.write(file);
            await stream.close();
        } catch (e) {
            // Until it lets go of the file, nothing can delete it.
            await stream.abort().catch(() => {});
            throw e;
        }
    })()""",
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
