package com.isycat.editormodule.extension

import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import toolkit.appshell.keys.KeyDeclaration
import toolkit.appshell.keys.KeyChord
import toolkit.files.FilePath
import toolkit.files.FileStore
import kotlin.reflect.KClass

/**
 * What a module's documents and services have to work with: one for each directory the host has open, or one for the
 * program where it has none. The console, the person's preferences and keymap, and what lasts while the directory is
 * open. Data and calls alone, so a module's part in another runtime has it too; its [DocumentContext] adds the host's
 * documents.
 */
interface ModuleContext {
    /** The directory the host works in (a game project's, a CAD assembly's); null for a program of single files. */
    val workspace: FilePath? get() = null

    /** The files the host works with: the computer's on the desktop, the origin's private files in a browser. */
    val files: FileStore get() = toolkit.files.systemFiles

    val log: Log

    /**
     * Where a document runs work of its own that waits (reading or writing [files]) for as long as the context lasts:
     * on the interface's thread, cancelled as the context closes.
     */
    val scope: kotlinx.coroutines.CoroutineScope

    /**
     * Where the host keeps the person's choices across directories, which a module keeps its own in under keys of its own;
     * null where none are kept, as in a tool or a test.
     */
    val preferences: toolkit.files.Preferences? get() = null

    /** The keys [command] is given in the person's keymap (`Ctrl+C`), for a menu to show beside it; null where none. */
    fun keys(command: Command): String? = null

    /** The keys [action] has in the person's keymap (`Ctrl+B`), for a tooltip to show; null where none. */
    fun keys(action: KeyDeclaration): String? = null

    /**
     * Whether [pressed] runs [command] in the person's keymap, for a panel or document that runs it on its own
     * (a panel's Copy and Paste); never while a field is being typed in.
     */
    fun runs(command: Command, pressed: KeyChord): Boolean = false

    /** Whether [pressed] is one of [action]'s keys in the person's keymap, for a text editor that runs its tab's actions itself, as it has the keyboard. */
    fun runs(action: KeyDeclaration, pressed: KeyChord): Boolean = false

    /**
     * The one [type] this directory shares among its documents, made by [make] the first time it is asked for and closed,
     * if it is [AutoCloseable], as the directory closes: what a module keeps for every document it opens.
     */
    fun <T : Any> shared(type: KClass<T>, make: () -> T): T

    /** The service of [type] a module provides, this directory's; null where none does. */
    fun <T : Any> service(type: KClass<T>): T? = null
}
