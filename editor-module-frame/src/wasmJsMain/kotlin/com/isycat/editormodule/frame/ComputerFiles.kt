@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.editormodule.host.HostPlatform
import kotlinx.browser.document
import kotlinx.coroutines.await
import org.w3c.dom.events.Event
import toolkit.files.FilePath
import kotlin.js.Promise

/** A file the browser handed over from the person's computer: its [name], and the browser's own handle on its bytes. */
class ComputerFile(val name: String, val handle: JsAny)

/**
 * The person's own files, which a page reaches only as the browser hands them over: picked in the browser's file picker
 * or dropped on the page. Each is kept among the origin's files under its own name, numbered where that name is
 * taken, so nothing kept there is written over; the host then opens it as it opens any of its files.
 */
interface ComputerFiles {
    /** The files picked in the browser's file picker, offered those of [patterns] (`*.note`, `*` for any); none where cancelled. */
    suspend fun pick(patterns: List<String>): List<ComputerFile>

    /** Keeps [file] among the origin's files; where it was kept. */
    suspend fun keep(file: ComputerFile): FilePath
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
        if (platform.files === toolkit.files.BrowserFileStore) {
            writeAtRoot(path.name, file.handle).await<JsAny?>()
        } else {
            val bytes = bytesOf(file.handle).await<JsAny>()
            platform.files.write(path, ByteArray(byteLength(bytes)) { byteAt(bytes, it) })
        }
        return path
    }
}

/** What a file input accepts for [patterns]: `.note,.txt`, or nothing, so any file, where one of them is `*`. */
internal fun acceptOf(patterns: List<String>): String =
    if (patterns.any(::isAny)) "" else patterns.joinToString(",") { it.removePrefix("*") }

/** Whether [name] is a file of one of [patterns] (`*.note`, or `*` for any). */
internal fun matches(name: String, patterns: List<String>): Boolean =
    patterns.any { isAny(it) || name.endsWith(it.removePrefix("*"), ignoreCase = true) }

private fun isAny(pattern: String) = pattern == "*" || pattern == "*.*"

/** `/name`, or `/name 2.ext`, `/name 3.ext` and on, the first that [free] says is free. */
internal suspend fun freePath(name: String, free: suspend (FilePath) -> Boolean): FilePath {
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    val stem = name.substring(0, dot)
    val extension = name.substring(dot)
    return generateSequence(1) { it + 1 }
        .map { number -> FilePath.of("/" + if (number == 1) name else "$stem $number$extension") }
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

private fun bytesOf(file: JsAny): Promise<JsAny> = js("file.arrayBuffer().then(b => new Uint8Array(b))")

private fun byteLength(bytes: JsAny): Int = js("bytes.length")

private fun byteAt(bytes: JsAny, index: Int): Byte = js("bytes[index]")
