package com.isycat.editormodule.host

import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import kotlin.reflect.KClass
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyDeclaration
import toolkit.appshell.keys.KeyScope
import toolkit.appshell.keys.Keymap
import toolkit.appshell.keys.chordOf
import toolkit.files.FilePath
import toolkit.files.Preferences

/**
 * What a program's documents have to work with on the host: its log and preferences, the person's keys, its other
 * documents, the directory it works in where it has one, and its modules' services and what they share, closed as the
 * program quits or works in another directory ([HostDocuments.openDirectory]).
 */
class HostContext internal constructor(
    private val documents: HostDocuments,
    override val preferences: Preferences?,
    /** The person's keys. */
    private val keymap: Keymap<Command>,
    /** The directory it works in, where it has one. */
    override val workspace: FilePath?,
) : DocumentContext, AutoCloseable {
    /** The platform's files, read and written on the host's own context for files ([HostPlatform.files]). */
    override val files: toolkit.files.FileStore get() = documents.platform.files

    override val log: Log get() = documents.log

    override val scope: kotlinx.coroutines.CoroutineScope =
        kotlinx.coroutines.CoroutineScope(documents.scope.coroutineContext + kotlinx.coroutines.SupervisorJob(documents.scope.coroutineContext[kotlinx.coroutines.Job]))

    /**
     * Opens [file] as Open does, in front: the document where it is open already; else null, as it opens off the
     * interface's thread and shows once read.
     */
    override fun open(file: FilePath): EditorDocument? {
        documents.open(file)
        // Of two views of it, the one that came forward.
        return documents.front?.takeIf { !it.untitled && it.file == file } ?: documents.documents.firstOrNull { !it.untitled && it.file == file }
    }

    override fun show(document: EditorDocument) = documents.show(document)

    override fun showStart() = documents.showStart()

    override fun chooseDirectory() = documents.chooseDirectory()

    override fun openPreferences(page: String?) = documents.openPreferences(page)

    override fun closePreferences() {
        documents.preferencesOpen = false
    }

    override fun quickSearch() {
        documents.searchAsked = true
    }

    override fun close(document: EditorDocument) {
        if (!documents.closes(document)) return
        if (document is PreferencesDocument) documents.preferencesOpen = false else documents.open.drop(document)
    }

    override fun preview(file: FilePath) = documents.preview(file)

    override fun keep(file: FilePath) = documents.keep(file)

    override fun replace(document: EditorDocument, with: EditorDocument) = documents.replace(document, with)

    override fun saved(document: EditorDocument) = documents.savedWork(document)

    override fun tell(notice: toolkit.ui.Notice, from: EditorDocument?): Boolean {
        documents.tell(notice, from)
        return true
    }

    override fun putAway(notice: toolkit.ui.Notice) = documents.putAway(notice)

    override val documentInFront: EditorDocument? get() = documents.front

    override fun keys(command: Command): String? = keymap.label(command)

    override fun keys(action: KeyDeclaration): String? = keymap.label(action)

    override fun runs(command: Command, pressed: KeyChord): Boolean = free(pressed) && keymap.runs(command, pressed, IN_A_DOCUMENT)

    override fun runs(command: Command, event: androidx.compose.ui.input.key.KeyEvent): Boolean = chordOf(event)?.let { runs(command, it) } == true

    override fun runs(action: KeyDeclaration, pressed: KeyChord): Boolean = pressed in chords(action)

    override fun runs(action: KeyDeclaration, event: androidx.compose.ui.input.key.KeyEvent): Boolean =
        chordOf(event)?.let { chord -> free(chord) && chord in chords(action) } == true

    private fun chords(action: KeyDeclaration): List<KeyChord> = keymap.chords(action)

    /** Whether [chord] is a key's own, not one a field being typed in takes, in the window the key is in. */
    private fun free(chord: KeyChord): Boolean = !(toolkit.ui.TextFocus.typing && chord.isAFields)

    private val sharedByType = LinkedHashMap<KClass<*>, Any>()

    override fun <T : Any> shared(type: KClass<T>, make: () -> T): T = locked(sharedByType) {
        @Suppress("UNCHECKED_CAST")
        sharedByType.getOrPut(type, make) as T
    }

    /** A module's service, made once and shared, closed with the rest as the program quits. */
    override fun <T : Any> service(type: KClass<T>): T? {
        val maker = documents.extensions.serviceMaker(type) ?: return null
        return shared(type) {
            val made = maker(this)
            require(type.isInstance(made)) { "the service made for ${type.simpleName} is a ${made::class.simpleName}" }
            @Suppress("UNCHECKED_CAST")
            made as T
        }
    }

    /** Closes what its modules shared, as the program quits. */
    override fun close() {
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        val shared = locked(sharedByType) { sharedByType.values.toList().also { sharedByType.clear() } }
        for (each in shared.reversed()) if (each is AutoCloseable) runCatching { each.close() }.onFailure { log.warning("${each::class.simpleName} did not close cleanly: ${it.message}") }
    }

    private companion object {
        /** Where a document's keys act: in its tab, and everywhere. */
        val IN_A_DOCUMENT = setOf(KeyScope.DOCUMENT, KeyScope.EVERYWHERE)
    }
}
