package com.isycat.editormodule.host

import com.isycat.editormodule.extension.ModuleContext
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.ExtensionCommand
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.ShortcutLine
import toolkit.appshell.PreferencesPage
import toolkit.appshell.keys.KeyDeclaration
import toolkit.appshell.keys.KeyScope
import toolkit.files.FilePath
import kotlin.reflect.KClass
import toolkit.text.SourceText

/**
 * What the modules a host runs added as they installed ([EditorExtensionHost]): their commands, keys, shortcut lines,
 * Preferences pages, file types, panels and services, each in the order given. A host with an engine holds one and adds its own on top.
 */
class HostExtensions : EditorExtensionHost {
    private val commandList = ArrayList<ExtensionCommand>()
    private val declaredKeys = LinkedHashMap<String, KeyDeclaration>()
    private val scopes = ArrayList<Pair<KeyScope, () -> Boolean>>()
    private val keysByModule = LinkedHashMap<SourceText, MutableList<KeyDeclaration>>()

    /** The name of the module installing now, whose section of the keys page the keys it declares go in. */
    private var installing: SourceText? = null
    private val presetList = ArrayList<toolkit.appshell.keys.KeyPreset>()
    private val shortcutLines = LinkedHashMap<SourceText, MutableList<ShortcutLine>>()
    private val pages = ArrayList<PreferencesPage>()
    private val services = LinkedHashMap<KClass<*>, (ModuleContext) -> Any>()
    private val fileTypes = ArrayList<FileDocumentType>()
    private val panelList = ArrayList<EditorPanel<PanelPlace>>()
    private val layerList = ArrayList<@androidx.compose.runtime.Composable (PanelPlace) -> Unit>()
    private val barItemList = ArrayList<@androidx.compose.runtime.Composable () -> Unit>()

    override fun command(command: ExtensionCommand) {
        commandList += command
    }

    override fun keys(declared: List<KeyDeclaration>) {
        for (key in declared) {
            require(key.key !in declaredKeys) { "the key ${key.key} is declared twice" }
            declaredKeys[key.key] = key
        }
        val module = checkNotNull(installing) { "keys are declared by a module as it installs" }
        keysByModule.getOrPut(module) { ArrayList() } += declared
    }

    /**
     * Has [install] add what the module called [name] brings: the keys it declares go in its section of the keys page
     * ([keySections]). A host that installs modules of its own forms ([of] installs the engine-free) installs each through it.
     */
    fun installing(name: SourceText, install: () -> Unit) {
        check(installing == null) { "one module installs at a time" }
        installing = name
        try {
            install()
        } finally {
            installing = null
        }
    }

    override fun keyPresets(presets: List<toolkit.appshell.keys.KeyPreset>) {
        presetList += presets
    }

    private val keepers = LinkedHashMap<SourceText, () -> toolkit.appshell.keys.Keymap<*>?>()

    override fun keysKeptIn(keeper: () -> toolkit.appshell.keys.Keymap<*>?) {
        keepers[checkNotNull(installing) { "keys are kept elsewhere by a module as it installs" }] = keeper
    }

    /** Has [keymap] keep each module's keys where the module says ([keysKeptIn]). */
    fun keepKeys(keymap: toolkit.appshell.keys.Keymap<*>) {
        for ((module, keeper) in keepers) keymap.keepActionsIn(keysByModule[module].orEmpty().mapTo(HashSet()) { it.key }, keeper)
    }

    /** The other programs' schemes the modules declared ([keyPresets]), one of each name. */
    val keyPresets: List<toolkit.appshell.keys.KeyPreset> get() = toolkit.appshell.keys.KeyPreset.merged(presetList)

    override fun keyScope(scope: KeyScope, on: () -> Boolean) {
        require(scopes.none { it.first == scope }) { "the key scope ${scope.id} is declared twice" }
        scopes += scope to on
    }

    /** The modules' key scopes on now, in the order declared ([EditorExtensionHost.keyScope]). */
    fun keyScopesOn(): List<KeyScope> = scopes.filter { (_, on) -> on() }.map { it.first }

    override fun shortcuts(group: SourceText, lines: List<ShortcutLine>) {
        shortcutLines.getOrPut(group) { ArrayList() } += lines
    }

    override fun preferences(page: PreferencesPage) {
        pages += page
    }

    override fun files(type: FileDocumentType) {
        require(fileTypes.none { it.id == type.id }) { "two file types are called ${type.id}" }
        fileTypes += type
    }

    override fun panel(panel: EditorPanel<PanelPlace>) {
        require(panelList.none { it.id == panel.id }) { "two modules add a panel called ${panel.id}" }
        panelList += panel
    }

    override fun layer(layer: @androidx.compose.runtime.Composable (PanelPlace) -> Unit) {
        layerList += layer
    }

    override fun barItem(item: @androidx.compose.runtime.Composable () -> Unit) {
        barItemList += item
    }

    override fun <T : Any> service(type: KClass<T>, make: (ModuleContext) -> T) {
        require(type !in services) { "two modules provide ${type.simpleName}" }
        services[type] = make
    }

    /** The modules' commands, which quick search finds. */
    val commands: List<ExtensionCommand> get() = commandList

    /** Every key the modules declared for their own contexts. */
    val keys: List<KeyDeclaration> get() = declaredKeys.values.toList()

    /** The modules' keys, a section for each module that declared any, by its name, in the order installed. */
    val keySections: List<toolkit.appshell.keys.KeySection>
        get() = keysByModule.map { (name, keys) -> toolkit.appshell.keys.KeySection(name, keys) }

    /** The modules' lines of the keyboard shortcuts window, by group. */
    val shortcuts: Map<SourceText, List<ShortcutLine>> get() = shortcutLines

    /** The Preferences pages the modules add. */
    val preferencesPages: List<PreferencesPage> get() = pages

    /** The file types the modules open, in the order added. */
    val files: List<FileDocumentType> get() = fileTypes

    /** The panels the modules add, in the order added. */
    val panels: List<EditorPanel<PanelPlace>> get() = panelList

    /**
     * The panels' show commands ([showCommand]), in the order added, for a program to list among its commands
     * ([HostSettings]) so the keymap and the keys page have them.
     */
    val panelCommands: List<com.isycat.editormodule.Command> get() = panelList.map(::showCommand)

    /** What the modules draw over the main window ([EditorExtensionHost.layer]), in the order added. */
    val layers: List<@androidx.compose.runtime.Composable (PanelPlace) -> Unit> get() = layerList

    /** The modules' signs in the window's bar ([EditorExtensionHost.barItem]), in the order added. */
    val barItems: List<@androidx.compose.runtime.Composable () -> Unit> get() = barItemList

    /** The types whose extensions or imports name [file]'s extension, any case, in the order added. */
    fun typesNaming(file: FilePath): List<FileDocumentType> {
        val extension = file.name.substringAfterLast('.', "").lowercase()
        return fileTypes.filter { type -> (type.extensions + type.imports).any { it.lowercase() == extension } }
    }

    /** The types that take any file no other takes (no extensions of their own, as a text editor), in the order added. */
    val typesForAnyFile: List<FileDocumentType> get() = fileTypes.filter { it.extensions.isEmpty() && it.imports.isEmpty() }

    /** The types that may open [file], in the order to try them: [typesNaming] it, then [typesForAnyFile]. */
    fun typesFor(file: FilePath): List<FileDocumentType> = typesNaming(file) + typesForAnyFile

    /** What makes the service of [type] a module provides, for each directory open; null where none does. */
    fun serviceMaker(type: KClass<*>): ((ModuleContext) -> Any)? = services[type]

    companion object {
        /**
         * [modules] installed, each once, in the order given; two of one id are refused. A module compiled against an API
         * this host does not run ([EditorModuleApi.runs]) is left out, and [log] says which, with both versions.
         */
        fun of(modules: List<EditorExtension>, log: Log? = null): HostExtensions = HostExtensions().also { host ->
            val ids = HashSet<String>()
            for (module in modules) {
                require(ids.add(module.id)) { "two editor modules are called ${module.id}" }
                if (!EditorModuleApi.runs(module.apiVersion)) {
                    val said = "The module ${module.id} was built for the editor module API ${module.apiVersion}; this program runs ${EditorModuleApi.VERSION}, so it is left out"
                    log?.error(said) ?: error(said)
                    continue
                }
                host.installing(module.name) { module.install(host) }
            }
        }
    }
}
