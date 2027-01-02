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
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import com.isycat.compose.ditto.standsInForKeys
import kotlinx.coroutines.launch
import toolkit.appshell.keys.DoubleTaps
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyHold
import toolkit.appshell.keys.KeyRecording
import toolkit.appshell.keys.ModifierHolds
import toolkit.appshell.keys.code
import toolkit.appshell.keys.modifiersOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import toolkit.appshell.keys.tapOf
import toolkit.appshell.keys.TEXT_EDITING_CHORDS
import toolkit.appshell.keys.typesText
import toolkit.appshell.keys.chordOf
import toolkit.ui.TextFocus
import toolkit.ui.isAltGraph
import kotlin.time.TimeSource

/**
 * One window's keys, in the same order on every target. [first], before what has the keyboard sees the key: only the
 * program's commands that act whatever has it ([HOST_COMMANDS], as Save, and the panels' show commands), but for a key the document in front has for an
 * action of its own that can act now, or a panel that shows has, which is theirs before it is the program's. Then what has the keyboard, a text field
 * taking its own first. [last], for a key nothing took: the document in front's own actions, then those of the panels
 * that show ([HostDocuments.panelActions]), a field typed in or not, then the rest of the program's commands. Where nothing in the interface has the keyboard (a view of a document's own), [only] takes the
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
            keymap.action(chord, actions())?.let { action ->
                action.run()
                return true
            }
            keymap.command(chord)?.let { perform(state, it, onSearch) }
            return true
        }
        if (typed(pressed)) return false
        if (!text.typing && keymap.startsChord(pressed, actions())) {
            pending = pressed
            return true
        }
        val command = keymap.command(pressed) ?: return false
        val anywhere = command in HOST_COMMANDS || state.docks.panelOf(command) != null
        if (!anywhere || action(pressed) != null) return false
        return perform(state, command, onSearch)
    }

    /** Whether [PANELS_KEY] is held down, whether its last press is a repeat of that, and whether the first turned the panels over. */
    private var panelsKeyDown = false
    private var panelsKeyRepeats = false
    private var panelsTurned = false

    private val taps = DoubleTaps()
    private val holds = ModifierHolds()

    /**
     * Any key, modifiers too, going [down] or up at [at] milliseconds, with the modifier keys [held] ([DoubleTaps.key])
     * and whether AltGr is ([ModifierHolds.key]): where it ends a modifier key's double tap ([KeyChord.doubleTap]), as
     * IntelliJ's Double Shift, what the tap runs, runs; where it is a modifier bound alone ([KeyChord.loneModifier]), what
     * it is bound to hears it ([KeyHold]). Whether it was taken.
     */
    fun tapped(key: Int, down: Boolean, held: Set<Int>, at: Long, altGraph: Boolean = false): Boolean =
        heard(run(taps.key(key, down, held, at)), key, down, held, altGraph)

    @Deprecated("Kept for programs built against 0.44.0", level = DeprecationLevel.HIDDEN)
    fun tapped(key: Int, down: Boolean, held: Set<Int>, at: Long): Boolean = tapped(key, down, held, at, altGraph = false)

    /** As [tapped], for a key event through Compose. */
    fun tapped(event: KeyEvent, at: Long): Boolean {
        val down = event.isDown ?: return false
        return heard(run(tapOf(taps, event, at)), event.key.code, down, modifiersOf(event), event.isAltGraph)
    }

    /** The key after its double tap, [ran] or not, which takes it from what it does alone. */
    private fun heard(ran: Boolean, key: Int, down: Boolean, held: Set<Int>, altGraph: Boolean): Boolean {
        if (ran) holds.interrupted()
        if (key == PANELS_KEY.key) {
            panelsKeyRepeats = down && panelsKeyDown
            panelsKeyDown = down
            if (!panelsKeyRepeats) panelsTurned = false
        }
        // The keys that go round the tabs by last use are let go: the tab they came to is the one used last.
        if (held.none { it != key && it in ROUND_KEYS } && (down || key in ROUND_KEYS) && !(down && key in ROUND_KEYS)) state.open.endRound()
        return holds.key(key, down, held, altGraph, ::holdOf) || ran
    }

    /**
     * Whether the frame gives [tapped] each key, pressed and let go, from the system itself, as a page does from its
     * browser: what Compose then tells of the same keys ([routesFirst], [overheard]) is not heard twice.
     */
    var toldBySystem: Boolean = false

    /**
     * [event], a key in a menu or dialog over the window, which has the keyboard to itself: another key than a modifier
     * held as it opened cancels that ([KeyHold.cancelled]), and its letting go is heard. Whether it was taken.
     */
    fun overheard(event: KeyEvent): Boolean {
        val down = event.isDown ?: return false
        return !toldBySystem && holds.key(event.key.code, down, modifiersOf(event), event.isAltGraph) { null }
    }

    /** What hears of a held modifier key's end where the window is not told of it, given by the frame; null where it is told of each. */
    var holdWatch: toolkit.appshell.keys.HoldWatch? by holds::watch

    /** The mouse was pressed or its wheel turned in the window: a modifier held alone is no longer alone ([KeyHold.cancelled]). */
    fun interrupted() = holds.interrupted()

    /** The window has the keyboard no more, or goes: a modifier held is cancelled, as its letting go may go elsewhere. */
    fun keyboardLeft() {
        state.open.endRound()
        holds.left()
        panelsKeyDown = false
    }

    /**
     * What [pressed], a modifier key alone, does here: what is bound to it hears its press and its end, or runs as it is
     * let go where it has no use for those. Taken and doing nothing while a field is typed in or a menu is open. Null where
     * nothing is bound to it, or a dialog or a keys page has the keys, or a two-key chord waits for its second.
     */
    private fun holdOf(pressed: KeyChord): KeyHold? {
        if (standsAside() || pending != null) return null
        val action = action(pressed, actions())
        val command = if (action == null) state.settings.keymap.command(pressed) ?: return null else null
        if (text.typing || state.menuOpen || covered) return KeyHold {}
        if (action != null) return action.hold ?: KeyHold { if (action.enabled()) action.run() }
        return state.holdOf(command!!) ?: state.front?.takeIf { state.frontTakesKeys }?.holdOf(command) ?: KeyHold { perform(state, command, onSearch) }
    }

    /** Whether the shortcuts or the save prompt are over the document, which keep its actions from the keys. */
    private val covered: Boolean get() = state.shortcutsOpen || state.open.asking != null

    private fun run(tap: KeyChord?): Boolean {
        if (tap == null || standsAside()) return false
        val keymap = state.settings.keymap
        keymap.action(tap, actions())?.let { action ->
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

    private fun panelActions() = state.panelActions.filter { it.enabled() }

    /** What has keys of its own now, before the program's commands: the document in front, then the panels that show. */
    private fun actions() = frontActions() + panelActions()

    /**
     * The action [pressed] runs now. A field being typed in, or about to be (quick search's, a name being given), has the
     * keyboard, not the document behind it; a panel's keys act there too, but for those the field takes.
     */
    private fun action(pressed: KeyChord): KeyAction? = action(pressed, if (text.typing) panelActions() else actions())

    /** The action among [actions] that [pressed] runs where the person works now; null for none. */
    private fun action(pressed: KeyChord, actions: List<KeyAction>): KeyAction? {
        val keymap = state.settings.keymap
        // Asked only of a key with scopes of its own: most keys act wherever their tab is in front.
        val on = if (actions.any { it.scopes.isNotEmpty() && pressed in keymap.chords(it) }) state.keyScopesOn() else emptyList()
        return keymap.action(pressed, actions, on)
    }

    /**
     * Whether the program has a use of its own for the key of [event] here: a command of its keymap, or an action of the
     * document in front or a panel that shows that can act now. The window's own F12 (a bug report) leaves such a key to the program. What is
     * open over the document (the shortcuts, the save prompt) keeps its actions from the key.
     */
    fun binds(event: KeyEvent): Boolean {
        val pressed = chordOf(event) ?: return false
        if (!state.takesInput) return false
        if (state.settings.keymap.command(pressed) != null) return true
        return !covered && !typed(pressed) && action(pressed) != null
    }

    /** [pressed], which nothing that has the keyboard in the window took. Whether it was taken. */
    fun last(pressed: KeyChord): Boolean {
        if (standsAside() || typed(pressed)) return false
        val keymap = state.settings.keymap
        // One that cannot act now leaves its key to the program's commands; one heard only from the text it acts on let
        // the key through there, or never had it.
        action(pressed, (if (text.typing) panelActions() else actions()).filter { it.fromWindow })?.let { action ->
            action.run()
            return true
        }
        val command = keymap.command(pressed)
        // Tab is the floating panels' only where the program and the document have no use for it.
        if (command == null) {
            if (pressed != PANELS_KEY || text.typing || state.menuOpen || covered) return false
            // Held down, it turns them over once, and one held since a field not at all.
            if (panelsKeyRepeats) return panelsTurned
            panelsTurned = state.windowAreas[state.active]?.hidePanels() == true
            return panelsTurned
        }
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

    /** Whether [pressed] is the field's now typed in, for a program that hands its keys on to another. */
    fun leavesToField(pressed: KeyChord): Boolean = typed(pressed)

    private fun typed(pressed: KeyChord): Boolean = text.typing && pressed.isAFields

    /**
     * [event] through Compose, before what has the keyboard sees it: a modifier key's double tap ([tapped]), else a key
     * pressed to [first]. Whether it was taken.
     */
    fun routesFirst(event: KeyEvent): Boolean =
        // Compose's key events carry no time on every target: the time they arrive stands in.
        !toldBySystem && tapped(event, STARTED.elapsedNow().inWholeMilliseconds) ||
            event.type == KeyEventType.KeyDown && chordOf(event)?.let(::first) == true
}

/** Whether the key went down, or up; null for an event of neither, as a character typed. */
private val KeyEvent.isDown: Boolean? get() = when (type) {
    KeyEventType.KeyDown -> true
    KeyEventType.KeyUp -> false
    else -> null
}

/** Whether a field being typed in takes the chord, whatever the keymap gives it: it edits the field's text or types into it. */
internal val KeyChord.isAFields: Boolean get() = this in TEXT_EDITING_CHORDS || typesText

/**
 * A window's keys through Compose, as the browser and native frames take them: each pressed goes to [router]'s
 * [InputRouter.first] before what has the keyboard, and, where nothing took it, to [InputRouter.last]. Compose hands a
 * key only to what has the keyboard and what that is in, so while nothing in the window has it the window's own content
 * does ([keepsKeyboard]): a key pressed then reaches the program too, as the desktop window's hook has it.
 */
fun Modifier.routesKeys(router: InputRouter): Modifier =
    pointerInput(router) {
        awaitPointerEventScope {
            while (true) {
                val type = awaitPointerEvent(PointerEventPass.Initial).type
                if (type == PointerEventType.Press || type == PointerEventType.Scroll) router.interrupted()
            }
        }
    }.onPreviewKeyEvent(router::routesFirst)
        .onKeyEvent { event -> router.left(event) || event.type == KeyEventType.KeyDown && chordOf(event)?.let(router::last) == true }
        .keepsKeyboard()

/**
 * Has the keyboard while nothing in it does, so that the key hooks before it in the chain hear every key pressed in the
 * window, also after a dialog or a view that had the keyboard went. Around all a window holds.
 */
fun Modifier.keepsKeyboard(): Modifier = composed {
    val keyboard = remember { FocusRequester() }
    var within by remember { mutableStateOf(false) }
    var own by remember { mutableStateOf(false) }
    val soon = rememberCoroutineScope()
    LaunchedEffect(within) { if (!within) keyboard.requestFocus() }
    focusRequester(keyboard)
        .onFocusChanged {
            within = it.hasFocus
            own = it.isFocused
            // Before the next key, not with the next frame: one pressed as the view it was in goes, as the second Tab of
            // Ctrl+Tab twice over, would reach nothing. What comes in that view's place may have taken it by then.
            if (!within) soon.launch { if (!within) keyboard.requestFocus() }
        }
        // Never a stop of Tab's: it takes the keyboard only while nothing in it has it.
        .focusProperties { canFocus = own || !within }
        // A question over a view takes it from here at once.
        .standsInForKeys()
        .focusTarget()
}

/** Hides the panels floating over a document and shows them again ([WindowAreas.hidePanels]). */
private val PANELS_KEY = KeyChord(KeyCodes.TAB)

/** The modifier keys that, held, keep a round of the tabs by last use going ([HostDocuments.cycleUsed]); Shift only turns it round. */
private val ROUND_KEYS = setOf(KeyCodes.CONTROL, KeyCodes.ALT, KeyCodes.META)

private val STARTED = TimeSource.Monotonic.markNow()
