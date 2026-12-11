package com.isycat.editormodule.host

import com.isycat.editormodule.extension.EditorDocument
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A session is made the same way on every target, and closes one way: asked, its kept work gone, then the frame told. */
class EditorSessionTest {
    @Test
    fun quitEndsOnceTheKeptWorkIsGoneAndNeverBlocks() = runTest {
        val host = MemoryHost()
        val file = FilePath.of("/notes/today.line")
        host.files.files[file] = "first".encodeToByteArray()
        val closing = CompletableDeferred<Unit>()
        val recovery = object : DocumentRecovery {
            var closed = false
            override fun copyOf(document: EditorDocument, extension: String) = FilePath.of("/kept/1.$extension")
            override suspend fun noted(copy: FilePath, file: FilePath?, title: String, type: String?) {}
            override fun forget(document: EditorDocument): List<FilePath> = emptyList()
            override suspend fun delete(files: List<FilePath>) {}
            override suspend fun close() {
                closing.await()
                closed = true
            }
            override suspend fun left(): List<DocumentRecovery.Kept> = emptyList()
            override suspend fun claim(kept: List<DocumentRecovery.Kept>) = kept
            override suspend fun release(kept: List<DocumentRecovery.Kept>) {}
            override suspend fun setAside(kept: DocumentRecovery.Kept) = kept.copy
            override suspend fun tooLarge(file: FilePath) = false
        }
        var quit = 0
        val module = LineModule("test.session", read = { context, at -> context.files.read(at).decodeToString() }, write = { _, _, _ -> })
        val session = EditorSession(
            EditorProgram("lines", "Lines") {}, listOf(module), CoroutineScope(Dispatchers.Unconfined), NoDialogs,
            SessionHome(null, recovery, null), onQuit = { quit++ }, platform = host,
        )
        session.open(listOf(file))
        assertEquals("today.line", session.documents.front?.title)
        session.quit()
        assertEquals(0, quit, "the frame waits while the kept work goes, the interface free")
        assertFalse(recovery.closed)
        closing.complete(Unit)
        assertTrue(recovery.closed)
        assertEquals(1, quit)
    }
    @Test
    fun aProgramWorkingInDirectoriesOpensTheDirectoryItIsGiven() = runTest {
        val host = MemoryHost()
        val file = FilePath.of("/project/notes/today.line")
        host.files.files[file] = "first".encodeToByteArray()
        val module = LineModule("test.session", read = { context, at -> context.files.read(at).decodeToString() }, write = { _, _, _ -> })
        val session = EditorSession(
            EditorProgram("lines", "Lines", directories = true) {}, listOf(module), CoroutineScope(Dispatchers.Unconfined), NoDialogs,
            SessionHome(null, null, null), onQuit = {}, platform = host,
        )
        session.open(listOf(FilePath.of("/project")))
        assertEquals(FilePath.of("/project"), session.documents.workspace)
        session.open(listOf(file))
        assertEquals("today.line", session.documents.front?.title)
    }

    @Test
    fun theModulesKeyPresetsAndTheProgramsAreOneSchemeOfEachName() {
        val f4 = toolkit.appshell.keys.KeyChord(toolkit.appshell.keys.KeyCodes.F4)
        val f5 = toolkit.appshell.keys.KeyChord(toolkit.appshell.keys.KeyCodes.F5)
        val module = object : com.isycat.editormodule.extension.EditorExtension {
            override val id = "test.presets"
            override val name = "Presets"
            override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION
            override fun install(host: com.isycat.editormodule.extension.EditorExtensionHost) =
                host.keyPresets(listOf(toolkit.appshell.keys.KeyPreset("Other", mapOf("code/find" to listOf(f4), "save" to listOf(f4)))))
        }
        val program = EditorProgram("lines", "Lines", keyPresets = listOf(toolkit.appshell.keys.KeyPreset("Other", mapOf("save" to listOf(f5))))) {}
        val session = EditorSession(program, listOf(module), CoroutineScope(Dispatchers.Unconfined), NoDialogs, SessionHome(null, null, null), onQuit = {}, platform = MemoryHost())
        val keymap = session.settings.keymap
        assertEquals(listOf(toolkit.appshell.keys.Keymap.STANDARD, "Other"), keymap.schemes)
        keymap.choose("Other")
        assertEquals(listOf(f5), keymap.chords(com.isycat.editormodule.Command.SAVE), "the program's own holds where both bind a key")
    }

    @Test
    fun aModulesKeysAreKeptWhereTheModuleSays() {
        val f4 = toolkit.appshell.keys.KeyChord(toolkit.appshell.keys.KeyCodes.F4)
        val context = toolkit.appshell.keys.KeyContext("code", "Code")
        val find = toolkit.appshell.keys.KeyDeclaration("find", "Find", "", context, emptyList())
        var file: String? = "scheme = Mine\n[Mine]\ncode/find = F4\n"
        val theirs = toolkit.appshell.keys.Keymap(emptyList<toolkit.appshell.keys.KeyCommand>(), { file }, { file = it })
        var keptThere = true
        val module = object : com.isycat.editormodule.extension.EditorExtension {
            override val id = "test.kept"
            override val name = "Kept"
            override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION
            override fun install(host: com.isycat.editormodule.extension.EditorExtensionHost) {
                host.keys(listOf(find))
                host.keysKeptIn { if (keptThere) theirs else null }
            }
        }
        val session = EditorSession(EditorProgram("lines", "Lines") {}, listOf(module), CoroutineScope(Dispatchers.Unconfined), NoDialogs, SessionHome(null, null, null), onQuit = {}, platform = MemoryHost())
        assertEquals(listOf(f4), session.settings.keymap.chords(find))
        keptThere = false
        assertEquals(emptyList(), session.settings.keymap.chords(find))
    }

    @Test
    fun theProgramSaysWhetherItsNewMakesADocument() {
        fun made(newMakesDocument: Boolean) = EditorSession(
            EditorProgram("lines", "Lines", newMakesDocument = newMakesDocument) {}, emptyList(), CoroutineScope(Dispatchers.Unconfined), NoDialogs,
            SessionHome(null, null, null), onQuit = {}, platform = MemoryHost(),
        ).documents.newMakesDocument
        assertTrue(made(newMakesDocument = true))
        assertFalse(made(newMakesDocument = false), "its start, by default")
    }
}
