package com.isycat.editormodule.host

import com.isycat.compose.ditto.BarFill
import toolkit.appshell.InterfaceSettings
import toolkit.appshell.keys.KeyCommand
import toolkit.appshell.keys.KeyPreset
import toolkit.appshell.keys.KeyScope
import toolkit.appshell.keys.Keymap
import toolkit.appshell.keys.PersonKeymap
import toolkit.files.Preferences

/**
 * What every program on the host keeps of the person's choices in [store], shared by the programs that share its directory:
 * how large it draws its interface and its window buttons' spacing, and which keys run its [commands], which act in
 * [scopes], with the shipped schemes [presets] beside the standard one, which binds them by [standard] where the program gives them its own keys (Keymap's `standard`); [KeyScope.VIEW] among them only where the program has a main view, which its keys page calls [mainView]. Without a
 * store, as in tests, the defaults hold for the session.
 */
class HostSettings<C : KeyCommand>(
    store: Preferences?,
    commands: List<C>,
    scopes: List<KeyScope>,
    val mainView: String? = null,
    presets: List<KeyPreset> = emptyList(),
    standard: Map<String, List<toolkit.appshell.keys.KeyChord>> = emptyMap(),
    /** The keymap the program already keys its commands by, where it made one before the host's window ([keymap]). */
    madeKeymap: Keymap<C>? = null,
    /**
     * The panels the program draws over its documents rather than docking them beside, where it has any: where each is,
     * kept as the person leaves it, and listed in the host's menu.
     */
    val overPanels: OverPanels? = null,
) {
    init {
        require((KeyScope.VIEW in scopes) == (mainView != null)) { "keys act in a main view only where the program names one" }
    }

    /** The interface's size and the window buttons' spacing. */
    val interfaceSettings = InterfaceSettings(store)

    /** Which keys run which commands: the defaults, but for those the person chose. */
    val keymap: Keymap<C> = madeKeymap ?: PersonKeymap.of(commands, scopes, store, presets, standard)

    /** How large the program draws its interface, as a share of the size the system sets: 1 draws it as set. */
    var interfaceSize: Double
        get() = interfaceSettings.interfaceSize
        set(value) = interfaceSettings.chooseInterfaceSize(value)

    /** Moves the interface size [steps] sizes up, or down when negative, as Ctrl and = or - do. */
    fun stepInterfaceSize(steps: Int) = interfaceSettings.stepInterfaceSize(steps)

    /** Whether the window's buttons are spaced wide, as the interface settings say. */
    val wideWindowButtons: Boolean get() = interfaceSettings.wideWindowButtons

    /** Whether action bars hold their tools alone or more buttons too, as the interface settings say. */
    val actionBar: BarFill get() = interfaceSettings.actionBar

    /** Whether the host keeps copies of unsaved documents against a crash, as the interface settings say. */
    var keepUnsavedWork: Boolean
        get() = interfaceSettings.keepUnsavedWork
        set(value) = interfaceSettings.chooseKeepUnsavedWork(value)
}
