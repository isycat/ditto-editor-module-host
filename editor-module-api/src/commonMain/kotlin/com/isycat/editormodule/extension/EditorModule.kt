package com.isycat.editormodule.extension

import kotlin.reflect.KClass
import toolkit.text.SourceText

/** The editor module API's version, which a module was compiled against ([EditorModule.apiVersion]). */
object EditorModuleApi {
    /**
     * Major and minor, "0.8": a host installs a module whose major is its own and whose minor is at most its own, and
     * leaves out any other, saying which and why.
     */
    const val VERSION: String = "0.9"

    /** Whether a module compiled against [module] runs in a host of [host]: the same major, a minor at most the host's. */
    fun runs(module: String, host: String = VERSION): Boolean {
        val (moduleMajor, moduleMinor) = parts(module) ?: return false
        val (hostMajor, hostMinor) = parts(host) ?: return false
        return moduleMajor == hostMajor && moduleMinor <= hostMinor
    }

    private fun parts(version: String): Pair<Int, Int>? {
        val numbers = version.split('.').map { it.toIntOrNull() ?: return null }
        return if (numbers.size == 2) numbers[0] to numbers[1] else null
    }
}

/**
 * What a module is, as a host knows it before it installs anything: what it declares (docs/module-api-split.md) needs
 * no interface, so a part of a module in another runtime declares through it too.
 */
interface EditorModule {
    /** What names it, as `ditto.parts`: unique among modules. */
    val id: String

    /**
     * What the person knows it by, as the keys page heads the keys it declares ([ModuleDeclarations.keys]): "Code".
     * English, translated where it is shown.
     */
    val name: SourceText

    /**
     * The API version it was compiled against: `override val apiVersion = EditorModuleApi.VERSION`, which the compiler
     * writes into the module as it stood then. The host checks it ([EditorModuleApi.runs]) before it installs anything.
     */
    val apiVersion: String
}

/** What a module declares as the host starts: data and calls, no interface, so any runtime can declare them. */
interface ModuleDeclarations {
    /** A command quick search finds, run by name, as the host's own commands are. */
    fun command(command: ExtensionCommand)

    /**
     * Keys of the module's own contexts, its tabs' and tools' ([toolkit.appshell.keys.KeyDeclaration]): the keymap and
     * the keys page know them from the start, so every one can be found and rebound before anything of the module is
     * open, and clashes within a context are told there. Its tabs and tools then run them as
     * [toolkit.appshell.keys.KeyAction]s made from these. Each key once, by its context and id. The keys page lists them
     * under the heading each gives ([toolkit.appshell.keys.KeyDeclaration.heading]), beside the program's commands of
     * that heading, and those without one under the module's [EditorModule.name], each context under its own heading:
     * the same keys may do one thing in one module's context and another in another's.
     */
    fun keys(declared: List<toolkit.appshell.keys.KeyDeclaration>)

    /**
     * How other programs bind the module's keys and the host's shared commands, for the system the host runs on: schemes
     * named for those programs ([toolkit.appshell.keys.KeyPreset]), which the host offers beside its standard one and
     * asks for on its first start. Presets of one name from several modules and the program are one scheme.
     */
    fun keyPresets(presets: List<toolkit.appshell.keys.KeyPreset>) {}

    /**
     * Where the module's keys ([keys]) are kept, read as state: null for the program's own keymap, else the keymap
     * [keeper] gives, another program's (a code editor's keys kept with the code editor's own program, as the person
     * chose), which the program's keymap and keys page then read and change them in ([toolkit.appshell.keys.Keymap.keepActionsIn]).
     */
    fun keysKeptIn(keeper: () -> toolkit.appshell.keys.Keymap<*>?) {}

    /**
     * A scope its keys can act in ([toolkit.appshell.keys.KeyDeclaration.scopes]), on while [on] says so: in a sketch,
     * with something movable picked. A key in front acting in scopes of its own runs only where one of them is on, the
     * one in the scope declared first among those on going first; the host's own [toolkit.appshell.keys.KeyScope.DOCUMENT]
     * and [toolkit.appshell.keys.KeyScope.EVERYWHERE] are on as the host knows them, and come after every module's.
     */
    fun keyScope(scope: toolkit.appshell.keys.KeyScope, on: () -> Boolean) {}

    /**
     * Lines of the keyboard shortcuts window for what the module's tools answer, under [group]: they join the host's
     * group of that title, ahead of its own lines, or make a group of their own after the host's.
     */
    fun shortcuts(group: SourceText, lines: List<ShortcutLine>) {}

    /**
     * Provides a service of [type] to every other module's documents, one made by [make] for each directory the host has
     * open ([ModuleContext.service]): modules reach each other through such services alone, never by depending on
     * each other. One module provides each type.
     */
    fun <T : Any> service(type: KClass<T>, make: (ModuleContext) -> T)
}

/** A kind of file a module opens as documents, as it is named and found, before anything of it opens. */
interface FileType {
    /** Unique among types: "ditto.part". Names its recent files and its crash copies. */
    val id: String

    /** What its files are called in dialogs: "dittoCAD parts". */
    val name: SourceText

    /**
     * The extensions it opens and saves, without dots, the first the one a new document is saved as. Empty: any file no
     * other type takes, as a text editor's.
     */
    val extensions: List<String>

    /** Extensions it opens by bringing the file in, never saving it so. */
    val imports: List<String> get() = emptyList()
}
