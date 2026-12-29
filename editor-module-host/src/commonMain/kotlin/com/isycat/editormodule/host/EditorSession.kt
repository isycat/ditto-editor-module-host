package com.isycat.editormodule.host

import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.LogWriter
import com.isycat.editormodule.extension.EditorExtension
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import toolkit.files.FilePath
import toolkit.files.Preferences

/**
 * A program's run on the host, made the same way on every target: its modules installed, the person's choices, what it
 * says, its documents, and its unsaved work kept against a crash every [KEEP_UNSAVED_MILLIS]. A frame (the desktop's
 * windows, a native window, a page) shows it and closes through [quit]; none builds these parts by hand.
 */
class EditorSession(
    val program: EditorProgram,
    modules: List<EditorExtension>,
    /** The interface's scope: the session's work runs on it, and ends with it. */
    val scope: CoroutineScope,
    /** The platform's dialogs, where Open and Save as ask. */
    val dialogs: HostDialogs,
    /** Where it keeps the person's choices, its unsaved work and what it says ([sessionHome]; [SessionHome.NOTHING] keeps nothing). */
    val home: SessionHome,
    /** What the frame does once Quit leaves nothing unsaved: lets its windows go. */
    val onQuit: () -> Unit,
    val platform: HostPlatform = systemHost,
    /** Where it says what went wrong: its home's log, or one the program made first, to say what failed before it ran. */
    val log: Log = Log(file = home.log),
    /** The settings the program made first, to bind the same keymap the host does; the host makes its own where none. */
    shared: HostSettings<Command>? = null,
    /** The modules, where the program installed them first, as while its window opens; the session installs [modules] where none. */
    installed: HostExtensions? = null,
    /** The documents, as the program has them: the host's own unless it makes its own kind (as an IDE opening directories does). */
    makeDocuments: (EditorSession) -> HostDocuments = { session -> session.standardDocuments() },
) {
    val extensions: HostExtensions = installed ?: HostExtensions.of(modules, log)
    private val without: Set<Command> = program.without + listOfNotNull(Command.QUIT.takeUnless { platform.quits })
    val settings: HostSettings<Command> = (shared?.also { it.keymap.leaveOut(without) } ?: HostSettings(home.preferences, Command.STANDARD - without, program.keyScopes, program.mainView, toolkit.appshell.keys.KeyPreset.merged(program.keyPresets + extensions.keyPresets), program.standardKeys))
        .also { extensions.keepKeys(it.keymap) }
    val documents: HostDocuments = makeDocuments(this).also {
        it.docks.sizes = program.dockSizes
        it.docks.codeSizes = program.codeDockSizes
        it.docks.closed = program.closedPanes
    }

    init {
        if (home.recovery != null) scope.launch {
            while (true) {
                delay(KEEP_UNSAVED_MILLIS)
                documents.keepUnsaved()
            }
        }
    }

    /** The host's documents for this session, as [makeDocuments] makes them by default. */
    fun standardDocuments(): HostDocuments =
        HostDocuments(
            program.name, extensions, log, dialogs, scope, home.preferences, settings, onQuit, platform, home.recovery,
            newMakesDocument = program.newMakesDocument,
        )

    /**
     * Opens [files], as a file association or the command line names them. For a program that works in a directory
     * ([EditorProgram.directories]) one that names a directory is worked in (the first; later ones are left, as one
     * window works in one), and a file opens in the directory its documents work it in ([HostDocuments.open]).
     */
    fun open(files: List<FilePath>) {
        if (!program.directories) return files.forEach(documents::open)
        scope.launch {
            val kinds = files.map { file -> file to runCatching { platform.files.kind(file) }.getOrNull() }
            kinds.firstOrNull { it.second == toolkit.files.FileKind.DIRECTORY }?.let { documents.openDirectory(it.first) }
            for ((file, kind) in kinds) if (kind != toolkit.files.FileKind.DIRECTORY) documents.open(file)
        }
    }

    /**
     * Quits, the one way every frame closes: asks once about every document with work unsaved, keeps nothing more once
     * it was let go, waits for the kept work to go, then [onQuit].
     */
    fun quit() = documents.quit()
}

/**
 * Where a session keeps what lasts beyond it: the person's [preferences], its unsaved work against a crash ([recovery]),
 * and what it says ([log]); each null where it keeps none.
 */
class SessionHome(val preferences: Preferences?, val recovery: DocumentRecovery?, val log: LogWriter?) {
    companion object {
        /** A run that keeps nothing, as a check or a program off the screen. */
        val NOTHING = SessionHome(null, null, null)
    }
}

/**
 * Where [program] (its id) keeps what lasts on this platform, under [directory], which the person can see: its
 * `preferences`, its `recovery` and its `logs` (a [com.isycat.editormodule.LogFile] a run, the oldest let go in
 * [scope]) on the desktop; the origin's own storage and files in a browser.
 */
expect fun sessionHome(directory: FilePath, program: String, scope: CoroutineScope): SessionHome

/** How often a session keeps its documents' unsaved work against a crash ([HostDocuments.keepUnsaved]). */
const val KEEP_UNSAVED_MILLIS = 60_000L
