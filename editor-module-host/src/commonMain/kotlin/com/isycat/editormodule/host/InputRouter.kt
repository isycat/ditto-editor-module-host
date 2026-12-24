package com.isycat.editormodule.host

import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import toolkit.appshell.keys.DoubleTaps
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyRecording
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import toolkit.appshell.keys.tapOf
import toolkit.appshell.keys.TEXT_EDITING_CHORDS
import toolkit.appshell.keys.typesText
import toolkit.appshell.keys.chordOf
import toolkit.ui.TextFocus
import kotlin.time.TimeSource

/**
 * One window's keys, in the same order on every target. [first], before what has the keyboard sees the key: only the
 * program's commands that act whatever has it ([HOST_COMMANDS], as Save, and the panels' show commands), but for a key the document in front has for an
 * action of its own that can act now, which is the document's before it is the program's. Then what has the keyboard, a text field
 * taking its own first. [last], for a key nothing took: the document in front's own actions, then the rest of the
 * program's commands. Where nothing in the interface has the keyboard (a view of a document's own), [only] takes the
 * key at once, so none is lost. While a field in this window ([text]) is typed in, the text keys are the field's, never
 * the program's; a field in another window has no say.
 *
 * [Stable] by name, as what changes of it is state: left to the compiler, Kotlin/Wasm reads whether it is before the file
 * that says so is initialised, and the first composition of [EditorWindow] remembers one value fewer than the next reads.
 */
@Stable
class InputRouter(private val state: HostDocuments, val text: TextFocus, private val onSearch: () -> Unit) {
    /** The first key of a two-key chord ([KeyChord.then]), pressed, waiting for the key after it. */
    var pending: KeyChord? by mutableStateOf(null)
        private set

    /**
     * [pressed], before what has the keyboard in the window sees it. Whether it was taken. A two-key chord's keys are
     * all taken here, as VS Code takes them: the first waits for the second ([pending]), and the second runs what the
     * two run, or nothing where they run nothing, never reaching what has the keyboard on its own.
     */
    fun first(pressed: KeyChord): Boolean {
        TextFocus.keysIn(text)
        if (standsAside()) return false
        val keymap = state.settings.keymap
        val waiting = pending
        if (waiting != null) {
            pending = null
            val chord = waiting.copy(then = pressed)
            keymap.action(chord, frontActions())?.let { action ->
                action.run()
                return true
            }
            keymap.command(chord)?.let { perform(state, it, onSearch) }
            return true
        }
        if (typed(pressed)) return false
        if (!text.typing && keymap.startsChord(pressed, frontActions())) {
            pending = pressed
            return true
        }
        val command = keymap.command(pressed) ?: return false
        val anywhere = command in HOST_COMMANDS || state.docks.panelOf(command) != null
        if (!anywhere || !text.typing && frontAction(pressed, frontActions()) != null) return false
        return perform(state, command, onSearch)
    }

    private val taps = DoubleTaps()

    /**
     * Any key, modifiers too, going [down] or up at [at] milliseconds, with the modifier keys [held] ([DoubleTaps.key]):
     * where it ends a modifier key's double tap ([KeyChord.doubleTap]), as IntelliJ's Double Shift, what the tap runs,
     * runs. Whether it was taken.
     */
    fun tapped(key: Int, down: Boolean, held: Set<Int>, at: Long): Boolean = run(taps.key(key, down, held, at))

    /** As [tapped], for a key event through Compose. */
    fun tapped(event: androidx.compose.ui.input.key.KeyEvent, at: Long): Boolean = run(tapOf(taps, event, at))

    private fun run(tap: KeyChord?): Boolean {
        if (tap == null || standsAside()) return false
        val keymap = state.settings.keymap
        keymap.action(tap, frontActions())?.let { action ->
            pending = null
            action.run()
            return true
        }
        val command = keymap.command(tap) ?: return false
        pending = null
        return perform(state, command, onSearch)
    }

    /** Whether the document in front holds every key pressed in a view of its own ([EditorDocument.holdsKeys]). */
    fun frontHoldsKeys(): Boolean = state.takesInput && state.front?.holdsKeys == true

    /**
     * Whether a keys page records the keys pressed ([KeyRecording]): they are its, none the program's; so are a dialog's
     * over the window ([TextFocus.behindDialog]). And while the program still opens what it shows ([HostDocuments.takesInput]) no key is anything's.
     */
    private fun standsAside(): Boolean {
        if (!KeyRecording.active && state.takesInput && !text.behindDialog) return false
        pending = null
        return true
    }

    private fun frontActions() = state.front?.takeIf { state.frontTakesKeys }?.keyActions.orEmpty().filter { it.enabled() }

    /** The action among [actions], the document in front's, that [pressed] runs where the person works now; null for none. */
    private fun frontAction(pressed: KeyChord, actions: List<KeyAction>): KeyAction? {
        val keymap = state.settings.keymap
        // Asked only of a key with scopes of its own: most keys act wherever their tab is in front.
        val on = if (actions.any { it.scopes.isNotEmpty() && pressed in keymap.chords(it) }) state.keyScopesOn() else emptyList()
        return keymap.action(pressed, actions, on)
    }

    /**
     * Whether the program has a use of its own for the key of [event] here: a command of its keymap, or an action of the
     * document in front that can act now. The window's own F12 (a bug report) leaves such a key to the program. What is
     * open over the document (the shortcuts, the save prompt) keeps its actions from the key.
     */
    fun binds(event: KeyEvent): Boolean {
        val pressed = chordOf(event) ?: return false
        if (!state.takesInput) return false
        if (state.settings.keymap.command(pressed) != null) return true
        val covered = state.shortcutsOpen || state.open.asking != null
        return !covered && !text.typing && frontAction(pressed, frontActions()) != null
    }

    /** [pressed], which nothing that has the keyboard in the window took. Whether it was taken. */
    fun last(pressed: KeyChord): Boolean {
        if (standsAside() || typed(pressed)) return false
        val keymap = state.settings.keymap
        // A field being typed in, or about to be (quick search's, a name being given), has the keyboard, not the
        // document behind it. One action that cannot act now leaves its key to the program's commands.
        if (!text.typing) {
            // One heard only from the text it acts on let the key through there, or never had it.
            frontAction(pressed, frontActions().filter { it.fromWindow })?.let { action ->
                action.run()
                return true
            }
        }
        val command = keymap.command(pressed) ?: return false
        return perform(state, command, onSearch)
    }

    /**
     * [event], which nothing that has the keyboard in the window took, to the document in front's own hearing
     * ([com.isycat.editormodule.extension.EditorDocument.keyLeft]) before [last]: never while a field is typed in.
     * Whether it was taken.
     */
    fun left(event: KeyEvent): Boolean = state.takesInput && !text.behindDialog && !text.typing && state.frontTakesKeys && state.front?.keyLeft(event) == true

    /** [pressed] where nothing in the interface has the keyboard: every step at once. Whether it was taken. */
    fun only(pressed: KeyChord): Boolean = first(pressed) || last(pressed)

    private fun typed(pressed: KeyChord): Boolean = text.typing && pressed.isAFields

    /**
     * [event] through Compose, before what has the keyboard sees it: a modifier key's double tap ([tapped]), else a key
     * pressed to [first]. Whether it was taken.
     */
    fun routesFirst(event: KeyEvent): Boolean =
        // Compose's key events carry no time on every target: the time they arrive stands in.
        tapped(event, STARTED.elapsedNow().inWholeMilliseconds) ||
            event.type == KeyEventType.KeyDown && chordOf(event)?.let(::first) == true
}

/** Whether a field being typed in takes the chord, whatever the keymap gives it: it edits the field's text or types into it. */
internal val KeyChord.isAFields: Boolean get() = this in TEXT_EDITING_CHORDS || typesText

/**
 * A window's keys through Compose, as the browser and native frames take them: each pressed goes to [router]'s
 * [InputRouter.first] before what has the keyboard, and, where nothing took it, to [InputRouter.last]. Compose hands a
 * key only to what has the keyboard and what that is in, so while nothing in the window has it the window's own content
 * does: a key pressed then reaches the program too, as the desktop window's hook has it.
 */
fun Modifier.routesKeys(router: InputRouter): Modifier = composed {
    val keyboard = remember { FocusRequester() }
    var within by remember { mutableStateOf(false) }
    var own by remember { mutableStateOf(false) }
    LaunchedEffect(within) { if (!within) keyboard.requestFocus() }
    onPreviewKeyEvent(router::routesFirst)
        .onKeyEvent { event -> router.left(event) || event.type == KeyEventType.KeyDown && chordOf(event)?.let(router::last) == true }
        .focusRequester(keyboard)
        .onFocusChanged {
            within = it.hasFocus
            own = it.isFocused
        }
        // Never a stop of Tab's: it takes the keyboard only while nothing in it has it.
        .focusProperties { canFocus = own || !within }
        .focusTarget()
}

private val STARTED = TimeSource.Monotonic.markNow()
