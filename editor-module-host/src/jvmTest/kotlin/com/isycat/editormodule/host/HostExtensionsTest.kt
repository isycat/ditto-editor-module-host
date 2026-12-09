package com.isycat.editormodule.host

import toolkit.files.FilePath
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.ExtensionCommand
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.ShortcutLine
import java.nio.file.Path
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import toolkit.appshell.keys.KeyContext
import toolkit.appshell.keys.KeyDeclaration
import toolkit.appshell.keys.action

/** A host with no engine holds what its modules add as they install, in the order they add it. */
class HostExtensionsTest {
    private class Notes(val directory: String)

    private fun module(id: String, name: String = id, api: String = com.isycat.editormodule.extension.EditorModuleApi.VERSION, install: (EditorExtensionHost) -> Unit) = object : EditorExtension {
        override val id = id
        override val name = name
        override val apiVersion = api
        override fun install(host: EditorExtensionHost) = install(host)
    }

    private val context = object : DocumentContext {
        override val log = Log()
        override val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        override fun show(document: EditorDocument) {}
        override fun close(document: EditorDocument) {}
        override fun <T : Any> shared(type: KClass<T>, make: () -> T): T = make()
    }

    @Test
    fun aModuleBuiltForAnotherApiIsLeftOutAndTheLogSaysWhich() {
        val log = Log()
        val host = HostExtensions.of(
            listOf(
                module("test.new", api = "0.99") { it.command(ExtensionCommand("Never", "") {}) },
                module("test.now") { it.command(ExtensionCommand("Now", "") {}) },
            ),
            log,
        )
        assertEquals(listOf("Now"), host.commands.map { it.title })
        val said = log.entries.single().message
        kotlin.test.assertTrue("test.new" in said && "0.99" in said && com.isycat.editormodule.extension.EditorModuleApi.VERSION in said, said)
    }

    @Test
    fun modulesAddCommandsKeysShortcutsAndServicesInOrder() {
        val key = KeyDeclaration("fold", "Fold", "Folds the part", KeyContext("parts", "Parts"), emptyList())
        val host = HostExtensions.of(
            listOf(
                module("test.parts") { host ->
                    host.command(ExtensionCommand("New part", "") {})
                    host.keys(listOf(key))
                    host.shortcuts("Parts", listOf(ShortcutLine.Gesture("Shift", "Snap")))
                    host.service(Notes::class) { Notes("parts") }
                },
                module("test.sketch") { host -> host.command(ExtensionCommand("New sketch", "") {}) },
            ),
        )
        assertEquals(listOf("New part", "New sketch"), host.commands.map { it.title })
        assertSame(key, host.keys.single())
        assertEquals(listOf("Parts"), host.shortcuts.keys.toList())
        assertEquals("parts", (host.serviceMaker(Notes::class)!!(context) as Notes).directory)
        assertNull(host.serviceMaker(String::class))
    }

    @Test
    fun eachModulesKeysAreASectionOfTheirOwnWhoseContextsMayShareKeysWithAnothers() {
        val f8 = listOf(toolkit.appshell.keys.KeyChord(java.awt.event.KeyEvent.VK_F8))
        val fold = KeyDeclaration("fold", "Fold", "Folds the part", KeyContext("parts", "Parts"), f8)
        val mirror = KeyDeclaration("mirror", "Mirror", "Mirrors the part", KeyContext("parts-mirror", "Mirroring"), emptyList())
        val run = KeyDeclaration("run", "Run", "Runs the sketch", KeyContext("sketch", "Sketch"), f8)
        val host = HostExtensions.of(
            listOf(
                module("test.parts", "Parts") { it.keys(listOf(fold, mirror)) },
                module("test.empty") {},
                module("test.sketch", "Sketches") { it.keys(listOf(run)) },
            ),
        )
        assertEquals(listOf("Parts" to listOf(fold, mirror), "Sketches" to listOf(run)), host.keySections.map { it.title to it.keys })
        // F8 is each context's own: in one module's tab it folds, in the other's it runs.
        val keymap = toolkit.appshell.keys.Keymap(emptyList<com.isycat.editormodule.Command>())
        val press = java.awt.event.KeyEvent(java.awt.Canvas(), java.awt.event.KeyEvent.KEY_PRESSED, 0, 0, java.awt.event.KeyEvent.VK_F8, java.awt.event.KeyEvent.CHAR_UNDEFINED)
        val folded = toolkit.appshell.keys.KeyAction(fold) {}
        val ran = toolkit.appshell.keys.KeyAction(run) {}
        assertSame(folded, keymap.action(press, listOf(folded)))
        assertSame(ran, keymap.action(press, listOf(ran)))
    }

    @Test
    fun twoModulesOfOneIdOrOneServiceOrOneKeyAreRefused() {
        val key = KeyDeclaration("fold", "Fold", "Folds the part", KeyContext("parts", "Parts"), emptyList())
        assertFailsWith<IllegalArgumentException> { HostExtensions.of(listOf(module("test.a") { it.keys(listOf(key)) }, module("test.b") { it.keys(listOf(key)) })) }
        assertFailsWith<IllegalArgumentException> { HostExtensions.of(listOf(module("test.a") {}, module("test.a") {})) }
        assertFailsWith<IllegalArgumentException> {
            HostExtensions.of(listOf(module("test.a") { it.service(Notes::class) { Notes("a") } }, module("test.b") { it.service(Notes::class) { Notes("b") } }))
        }
    }

    private fun type(id: String, vararg extensions: String) = object : FileDocumentType {
        override val id = id
        override val name = id
        override val icon = toolkit.ui.Icons.Code
        override val extensions = extensions.toList()
        override suspend fun open(context: DocumentContext, file: toolkit.files.FilePath): EditorDocument? = null
    }

    @Test
    fun aFileOpensAsTheTypesNamingItsExtensionThenThoseTakingAnyFile() {
        val text = type("test.text")
        val part = type("test.part", "part")
        val sketch = type("test.sketch", "sketch", "part")
        val host = HostExtensions.of(listOf(module("test.parts") { it.files(text); it.files(part); it.files(sketch) }))
        assertEquals(listOf(part, sketch, text), host.typesFor(FilePath.of("gear.PART")))
        assertEquals(listOf(text), host.typesFor(FilePath.of("notes.md")))
        val step = object : FileDocumentType by type("test.step") { override val imports = listOf("step") }
        val withImport = HostExtensions.of(listOf(module("test.import") { it.files(step); it.files(text) }))
        assertEquals(listOf(step, text), withImport.typesFor(FilePath.of("gear.step")))
        assertEquals(listOf(text), withImport.typesForAnyFile)
        assertFailsWith<IllegalArgumentException> { HostExtensions.of(listOf(module("test.a") { it.files(type("test.x")); it.files(type("test.x")) })) }
    }
}
