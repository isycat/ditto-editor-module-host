package com.isycat.editormodule.extension

/**
 * A module that adds a kind of work to an editor: a Gradle module of its own, which knows the editor only through this
 * API and which the editor knows not at all. A host finds every one on its class path as it starts
 * ([java.util.ServiceLoader]: the module lists its class in `META-INF/services/com.isycat.editormodule.extension.EditorExtension`)
 * and has each [install] what it brings, once, before any document opens.
 */
interface EditorExtension : EditorModule {
    /** Adds what it brings to [host]. */
    fun install(host: EditorExtensionHost)
}

/** What a module adds to as the host starts: its declarations ([ModuleDeclarations]), and what it opens and draws. */
interface EditorExtensionHost : ModuleDeclarations {
    /** A page of the module's own in Preferences, after the host's pages. */
    fun preferences(page: toolkit.appshell.PreferencesPage)

    /** A kind of file the module opens as documents, by its extensions ([FileType.extensions]). */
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
}

/**
 * One thing a document can be saved as ([FileDocumentType.saveTypes]): its [name] in the save dialog's list of types, "One
 * file", the [extensions] its files have, without dots, the first the one a name without any gets, and what it is for
 * ([about]), said as the pointer rests on it. With no [extensions] it is a project's directory, "Project directory (for
 * git)": [com.isycat.editormodule.extension.DocumentSnapshot.write] then gets the path of the directory, which it makes,
 * with nothing added to its name.
 *
 * A project can go [intoEmpty] directories that are there already, as one just cloned: those that hold nothing, or only git's
 * own files, a readme and a licence. It leaves those as they are, and writes none of its own over them.
 */
class SaveType(val name: toolkit.text.SourceText, val extensions: List<String>, val about: toolkit.text.SourceText = "", val intoEmpty: Boolean = false) {
    /** Whether it is a directory, not one file. */
    val directory: Boolean get() = extensions.isEmpty()

    /** Whether [file] has one of its [extensions], in any case. */
    fun names(file: toolkit.files.FilePath): Boolean = extensions.any { file.name.endsWith(".$it", ignoreCase = true) }
}

/** A kind of file a module opens as documents ([EditorExtensionHost.files]): its [FileType], its icon, and how it opens. */
interface FileDocumentType : FileType {
    val icon: androidx.compose.ui.graphics.vector.ImageVector

    /**
     * The document of [file], or null where it is not this type's after all (not text), read off the interface's thread
     * ([DocumentContext.files] reads it on any platform). Throws IllegalArgumentException, saying why, where the file does not read.
     */
    suspend fun open(context: DocumentContext, file: toolkit.files.FilePath): EditorDocument?

    /**
     * What its documents can be saved as, where that is more than one thing: as one file or as a project's directory. Save as
     * lists them, the first chosen for a document never saved, and asks anew each time it opens. Empty: one file, with the
     * first of [extensions].
     */
    val saveTypes: List<SaveType> get() = emptyList()

    /** The title of the dialog that asks where to save: "Save design". Null: "Save" and the document's own title. */
    val saveTitle: toolkit.text.SourceText? get() = null

    /** A new document, never saved; null where the type makes none. */
    fun new(context: DocumentContext): EditorDocument? = null

    /**
     * Work a run that ended without saving kept: [copy] as a document with unsaved work, of [file] (null: never saved).
     * Called off the interface's thread. Null where it keeps none.
     */
    suspend fun recover(context: DocumentContext, copy: toolkit.files.FilePath, file: toolkit.files.FilePath?): EditorDocument? = null
}
