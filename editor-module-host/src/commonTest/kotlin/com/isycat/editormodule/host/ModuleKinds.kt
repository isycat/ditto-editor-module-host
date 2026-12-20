package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.FileDocumentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.CoroutineContext
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import toolkit.files.Appending
import toolkit.files.FileEntry
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore
import toolkit.ui.model.UndoStack

/*
 * The three kinds of module a host takes (docs/multiplatform.md, IDE-63): one in common code, on every target the host
 * has; one in the JVM's code alone, on a JVM host; one in native code alone, on a native host. Each is installed as
 * every host installs its modules (HostExtensions.of), and its document opened, edited and saved through the host.
 */

/**
 * A module that edits `.line` files: one line of text, its own code reading and writing the file as the module's
 * target does ([read], [write]: the JVM's java.nio, native code's C calls, or the host's file store).
 */
class LineModule(
    override val id: String,
    private val read: suspend (DocumentContext, FilePath) -> String,
    private val write: suspend (DocumentContext, FilePath, String) -> Unit,
    private val keys: (Line) -> List<toolkit.appshell.keys.KeyAction> = { emptyList() },
) : EditorExtension {
    override val name = "Lines"
    override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

    override fun install(host: EditorExtensionHost) = host.files(object : FileDocumentType {
        override val id: String = "${this@LineModule.id}.line"
        override val name = "lines"
        override val icon = toolkit.ui.Icons.File
        override val extensions = listOf("line")

        override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument = Line(context, file, read(context, file))
    })

    inner class Line(private val context: DocumentContext, override val file: FilePath, var text: String) : EditorDocument {
        private var saved = text
        override val title: String get() = file.name
        override val undo: UndoStack? = null
        override val dirty: Boolean get() = text != saved
        override val keyActions: List<toolkit.appshell.keys.KeyAction> get() = keys(this)

        override suspend fun saveAndWait(): com.isycat.editormodule.extension.SaveOutcome {
            write(context, file, text)
            saved = text
            return com.isycat.editormodule.extension.SaveOutcome.Saved
        }

        @Composable
        override fun Content(modifier: Modifier) {}
    }
}

/** No dialog: nothing in these checks asks where. */
internal object NoDialogs : HostDialogs {
    override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
}

/**
 * [module], as a host on [platform] installs it, opens [file] (which holds "first"), and its edit is saved back through
 * the module's own code: what [stored] then reads.
 */
internal suspend fun checkModuleLoads(module: EditorExtension, platform: HostPlatform, file: FilePath, stored: suspend () -> String) {
    val documents = HostDocuments("Lines", HostExtensions.of(listOf(module)), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = platform)
    assertEquals(listOf("line"), documents.extensions.files.flatMap { it.extensions }, "the module's file type is the host's")
    documents.open(file)
    val line = documents.front as? LineModule.Line ?: error("the module's document did not open: ${documents.problem}")
    assertEquals("first", line.text)
    line.text = "second"
    assertTrue(documents.unsaved(line))
    documents.save(line)
    assertFalse(documents.unsaved(line), "saved")
    assertEquals("second", stored())
    documents.close(line)
    assertTrue(documents.documents.isEmpty())
}

/** Files kept in memory, as a host on any target may keep them: for the module in common code, which runs on every target. */
internal class MemoryFiles : FileStore {
    val files = LinkedHashMap<FilePath, ByteArray>()
    private val modifiedAt = HashMap<FilePath, Long>()
    private var clock = 0L

    override suspend fun read(file: FilePath): ByteArray = files[file] ?: throw FileProblem("There is no $file")

    override suspend fun write(file: FilePath, bytes: ByteArray) {
        files[file] = bytes
        modifiedAt[file] = ++clock
    }

    override suspend fun kind(path: FilePath): FileKind? = when {
        path in files -> FileKind.FILE
        files.keys.any { it.startsWith(path) } -> FileKind.DIRECTORY
        else -> null
    }

    override suspend fun entries(directory: FilePath): List<FileEntry> {
        val within = files.filterKeys { it != directory && it.startsWith(directory) }
        val here = within.filterKeys { it.parent == directory }.map { (path, bytes) -> FileEntry(path, FileKind.FILE, bytes.size.toLong(), modifiedAt[path] ?: 0L) }
        val below = within.keys.filter { it.parent != directory }
            .map { directory.resolve(it.names[directory.names.size]) }.distinct()
            .map { FileEntry(it, FileKind.DIRECTORY, 0L, 0L) }
        return here + below
    }

    override suspend fun makeDirectories(directory: FilePath) {}

    override suspend fun modified(path: FilePath): Long? = when (kind(path)) {
        FileKind.FILE -> modifiedAt[path] ?: 0L
        FileKind.DIRECTORY -> 0L
        null -> null
    }

    override suspend fun realPath(path: FilePath): FilePath = if (kind(path) != null) path else throw FileProblem("There is no $path")

    override suspend fun temporaryDirectory(prefix: String): FilePath = FilePath.of("/tmp/$prefix${files.size}")

    override suspend fun delete(path: FilePath) {
        files.remove(path)
        modifiedAt.remove(path)
    }

    override suspend fun move(from: FilePath, to: FilePath) {
        val moving = files.keys.filter { it == from || it.startsWith(from) }
        if (moving.isEmpty()) throw FileProblem("There is no $from")
        for (path in moving) {
            val bytes = files.remove(path)!!
            val timestamp = modifiedAt.remove(path) ?: ++clock
            val target = if (path == from) to else path.names.drop(from.names.size).fold(to) { at, name -> at.resolve(name) }
            files[target] = bytes
            modifiedAt[target] = timestamp
        }
    }

    override suspend fun size(file: FilePath): Long? = files[file]?.size?.toLong()

    override fun appending(file: FilePath): Appending = object : Appending {
        private var open = true

        // Made as it opens, as a disk's is.
        init {
            files.getOrPut(file) { ByteArray(0) }
            modifiedAt[file] = ++clock
        }

        override fun append(text: String) {
            if (open) {
                files[file] = (files[file] ?: ByteArray(0)) + text.encodeToByteArray()
                modifiedAt[file] = ++clock
            }
        }

        override fun close() {
            open = false
        }
    }
}

/** A host platform over [MemoryFiles], everything run at once. */
internal class MemoryHost(override val files: MemoryFiles = MemoryFiles()) : HostPlatform {
    override val opening: CoroutineContext = Dispatchers.Unconfined
    override suspend fun filesOf(directory: FilePath, going: () -> Boolean): List<FilePath> = files.files.keys.filter { it.startsWith(directory) }
    override fun reveal(file: FilePath, failed: (String) -> Unit) = failed("no file manager")
    override fun documentsDirectory(): FilePath = FilePath.of("/")
}
