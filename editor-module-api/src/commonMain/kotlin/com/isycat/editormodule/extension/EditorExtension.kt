package com.isycat.editormodule.extension

import kotlin.reflect.KClass
import toolkit.text.SourceText

/**
 * A module that adds a kind of work to an editor: a Gradle module of its own, which knows the editor only through this
 * API and which the editor knows not at all. A host finds every one on its class path as it starts
 * ([java.util.ServiceLoader]: the module lists its class in `META-INF/services/com.isycat.editormodule.extension.EditorExtension`)
 * and has each [install] what it brings, once, before any document opens.
 */
interface EditorExtension {
    /** What names it, as `ditto.parts`: unique among modules. */
    val id: String

    /**
     * What the person knows it by, as the keys page heads the keys it declares ([EditorExtensionHost.keys]): "Code".
     * English, translated where it is shown.
     */
    val name: SourceText

    /** Adds what it brings to [host]. */
    fun install(host: EditorExtensionHost)
}

/** What a module adds to as the host starts. */
interface EditorExtensionHost {
    /** A command quick search finds, run by name, as the host's own commands are. */
    fun command(command: ExtensionCommand)

    /**
     * Keys of the module's own contexts, its tabs' and tools' ([toolkit.appshell.keys.KeyDeclaration]): the keymap and
     * the keys page know them from the start, so every one can be found and rebound before anything of the module is
     * open, and clashes within a context are told there. Its tabs and tools then run them as
     * [toolkit.appshell.keys.KeyAction]s made from these. Each key once, by its context and id. The keys page lists them
     * under the module's [EditorExtension.name], each context under its own heading: the same keys may do one thing in
     * one module's context and another in another's.
     */
    fun keys(declared: List<toolkit.appshell.keys.KeyDeclaration>)

    /**
     * Lines of the keyboard shortcuts window for what the module's tools answer, under [group]: they join the host's
     * group of that title, ahead of its own lines, or make a group of their own after the host's.
     */
    fun shortcuts(group: SourceText, lines: List<ShortcutLine>) {}

    /** A page of the module's own in Preferences, after the host's pages. */
    fun preferences(page: toolkit.appshell.PreferencesPage)

    /** A kind of file the module opens as documents, by its extensions ([FileDocumentType.extensions]). */
    fun files(type: FileDocumentType)

    /**
     * A panel of the module's own beside the documents, shown beside those it says it shows beside
     * ([EditorPanel.showsBeside]): a tab docked where [EditorPanel.side] says until it is moved, laid out and saved as the
     * host's own panels are.
     */
    fun panel(panel: EditorPanel<PanelPlace>)

    /**
     * What the module draws over the host's main window while it runs, whichever of its panels show: popups that belong
     * to the whole window (the IDE's Find in Files, which its keys and the host's menu open), and effects that last as
     * long as the window. It lays out over the window's body, below the title bar, and takes no room there.
     */
    fun layer(layer: @androidx.compose.runtime.Composable (PanelPlace) -> Unit)

    /**
     * A sign of the module's own in the window's bar, after search, in the order added: the jobs its work runs
     * (toolkit.appshell.jobs.JobsSign), where it runs any. A host whose modules add none shows none: no sign stands for
     * work no module does.
     */
    fun barItem(item: @androidx.compose.runtime.Composable () -> Unit)

    /**
     * Provides a service of [type] to every other module's documents, one made by [make] for each directory the host has
     * open ([DocumentContext.service]): modules reach each other through such services alone, never by depending on
     * each other. One module provides each type.
     */
    fun <T : Any> service(type: KClass<T>, make: (DocumentContext) -> T)
}

/** A kind of file a module opens as a document ([EditorExtensionHost.files]). */
interface FileDocumentType {
    /** Unique among types: "ditto.part". Names its recent files and its crash copies. */
    val id: String

    /** What its files are called in dialogs: "dittoCAD parts". */
    val name: SourceText

    val icon: androidx.compose.ui.graphics.vector.ImageVector

    /**
     * The extensions it opens and saves, without dots, the first the one a new document is saved as. Empty: any file no
     * other type takes, as a text editor's.
     */
    val extensions: List<String>

    /** Extensions it opens by bringing the file in, never saving it so. */
    val imports: List<String> get() = emptyList()

    /**
     * The document of [file], or null where it is not this type's after all (not text), read off the interface's thread
     * ([DocumentContext.files] reads it on any platform). Throws IllegalArgumentException, saying why, where the file does not read.
     */
    suspend fun open(context: DocumentContext, file: toolkit.files.FilePath): EditorDocument?

    /** A new document, never saved; null where the type makes none. */
    fun new(context: DocumentContext): EditorDocument? = null

    /**
     * Work a run that ended without saving kept: [copy] as a document with unsaved work, of [file] (null: never saved).
     * Called off the interface's thread. Null where it keeps none.
     */
    suspend fun recover(context: DocumentContext, copy: toolkit.files.FilePath, file: toolkit.files.FilePath?): EditorDocument? = null
}
