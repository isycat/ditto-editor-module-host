package toolkit.appshell.keys

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import toolkit.text.listed
import toolkit.text.loc
import toolkit.ui.Crumb
import toolkit.ui.Dropdown
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.Metrics
import toolkit.ui.PreferencesPageHeader
import toolkit.ui.ScrollColumn
import toolkit.ui.SearchField
import toolkit.ui.Shape
import toolkit.ui.TextInput
import toolkit.ui.Theme
import toolkit.ui.Tip
import toolkit.ui.rememberHover

/**
 * Every command with the keys that run it, by group, found by what it does or by its keys. Clicking a command's keys
 * takes the next ones pressed in their place, taking them from any other command that had them, which the page then
 * says; Escape leaves them as they were. A command can be left without keys, or put back to its own.
 */
@Composable
fun KeyboardPage(
    keymap: Keymap<*>,
    modifier: Modifier,
    /** The keys of the tab or tool in front, of its own. */
    local: List<KeyAction> = emptyList(),
    /** Every module's keys, listed whether or not anything of it is open: a section for each module, by its name. */
    sections: List<KeySection> = emptyList(),
    /** What the program calls its main view, where keys act in [KeyScope.VIEW]: "the environment view"; null for none. */
    mainView: String? = null,
) {
    // Every module's keys, whether or not anything of it is open, and those the tab or tool in front adds of its own,
    // under the module that declared their context, or under their context's name where no module did.
    val modules = remember(local, sections) {
        val declared = sections.flatMap { it.keys }.mapTo(HashSet()) { it.key }
        val contexts = sections.flatMap { section -> section.keys.map { it.context } }.toSet()
        val extra = local.filter { it.key !in declared }
        sections.map { section -> KeySection(section.title, section.keys + extra.filter { it.context in section.keys.map { key -> key.context } }) } +
            KeySection.byContext(extra.filter { it.context !in contexts })
    }
    var query by remember { mutableStateOf("") }
    var capturing by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth()) {
        PreferencesPageHeader(
            "Every command back to the keys it starts with, in every program that shares these keys".loc, enabled = keymap.changed,
            onReset = {
                keymap.resetAll()
                capturing = null
                note = "Every command has its own keys again.".loc
            },
        ) {
            SearchField(query, { query = it }, Modifier.weight(1f), placeholder = "Find a command, or keys such as Ctrl+D".loc)
        }
        SchemeRow(keymap, onNote = { note = it })
        Label(
            note ?: "Click a command's keys, then press the ones you want for it; Escape keeps them as they were.".loc,
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = Theme.type.small,
            color = if (note != null) Theme.colors.accent else Theme.colors.textMuted, maxLines = 2,
        )
        // The groups, each a click away, as a long list's contents: where each heading stands in the list, as laid out.
        val scroll = androidx.compose.foundation.rememberScrollState()
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val headings = remember { HashMap<String, Int>() }
        val found = keymap.commands.filter { command -> matches(command, keymap, query) }
        val groups = keymap.commands.map { it.heading }.distinct()
        val foundSections = modules.map { section -> section to section.keys.filter { matches(it, keymap, query) } }.filter { it.second.isNotEmpty() }
        val shown = groups.filter { group -> found.any { it.heading == group } } + foundSections.map { it.first.title }.distinct()
        if (shown.size > 1) {
            // On a second line where the groups' names, longer in some languages, do not fit on one.
            FlowRow(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Label("Go to".loc, Modifier.padding(start = 4.dp, end = 2.dp), style = Theme.type.small, color = Theme.colors.textMuted)
                for (group in shown) {
                    Crumb(group.loc, current = false) {
                        headings[group]?.let { y -> scope.launch { scroll.animateScrollTo(y) } }
                    }
                }
            }
        }
        ScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(horizontal = 12.dp, vertical = 6.dp), state = scroll) {
            if (found.isEmpty() && foundSections.isEmpty()) Label("No command does “{query}” or runs from those keys.".loc("query" to query), style = Theme.type.small, color = Theme.colors.textMuted)
            for (group in groups) {
                val commands = found.filter { it.heading == group }
                if (commands.isEmpty()) continue
                Label(
                    group.loc,
                    Modifier.padding(top = 8.dp, bottom = 2.dp).onGloballyPositioned { place ->
                        // Where it stands in the list's content: on screen, plus how far the list has scrolled.
                        val top = place.positionInParent().y.toInt()
                        headings[group] = top
                    },
                    style = Theme.type.heading,
                )
                for (command in commands) {
                    KeyRow(
                        commandEntry(command, keymap, mainView), capturing == command.id,
                        onCapture = { capturing = it },
                        onPressed = { chord -> capturing = null; note = commandEntry(command, keymap, mainView).assign(chord) },
                        onNote = { note = it },
                    )
                }
            }
            // The modules' own keys, each module in a section of its own, by the tab or tool they act in, as rebindable
            // as any command: the same keys may do one thing in one module's context and another in another's.
            val all = modules.flatMap { it.keys }
            for ((section, keys) in foundSections) {
                Label(
                    section.title.loc,
                    Modifier.padding(top = 8.dp, bottom = 2.dp).onGloballyPositioned { place -> headings[section.title] = place.positionInParent().y.toInt() },
                    style = Theme.type.heading,
                )
                val contexts = keys.groupBy { it.context }
                for ((context, actions) in contexts) {
                    // A context named as its module is needs no heading of its own.
                    if (contexts.size > 1 || context.title != section.title) {
                        Label(context.title.loc, Modifier.padding(top = 6.dp, bottom = 2.dp), style = Theme.type.label, color = Theme.colors.textMuted)
                    }
                    for (action in actions) {
                        val entry = actionEntry(action, keymap, all, mainView)
                        KeyRow(
                            entry, capturing == entry.id,
                            onCapture = { capturing = it },
                            onPressed = { chord -> capturing = null; note = entry.assign(chord) },
                            onNote = { note = it },
                        )
                    }
                }
            }
        }
    }
}

/** Whether [command] is one [query] looks for: by what it does, or by the keys that run it. */
private fun matches(command: KeyCommand, keymap: Keymap<*>, query: String): Boolean {
    val wanted = query.trim()
    if (wanted.isEmpty()) return true
    return command.title.loc.contains(wanted, ignoreCase = true) || command.explains.loc.contains(wanted, ignoreCase = true) ||
        keymap.chords(command).any { it.toString().contains(wanted, ignoreCase = true) || keymap.text(it).contains(wanted, ignoreCase = true) }
}

/** The scheme in use, chosen among the standard one, the shipped presets and the person's own, copied, renamed or removed (put back where it was by mistake). */
@Composable
private fun SchemeRow(keymap: Keymap<*>, onNote: (String) -> Unit) {
    var naming by remember { mutableStateOf<String?>(null) }
    var typed by remember { mutableStateOf("") }
    var gone by remember { mutableStateOf<Keymap.RemovedScheme?>(null) }
    val focus = remember { FocusRequester() }
    Row(Modifier.fillMaxWidth().height(Metrics.rowHeight + 6.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (naming != null) {
            LaunchedEffect(naming) { focus.requestFocus() }
            TextInput(
                typed, { name ->
                    val renaming = naming == "rename"
                    val problem = if (renaming) keymap.rename(name) else keymap.copy(name)
                    if (problem == null) { naming = null; onNote(if (renaming) "Renamed to {scheme}.".loc("scheme" to schemeName(keymap.scheme)) else "Keys now by {scheme}, a copy to change.".loc("scheme" to schemeName(keymap.scheme))) } else onNote(problem)
                },
                Modifier.weight(1f).testTag("scheme name"), placeholder = if (naming == "rename") "A new name for {scheme}".loc("scheme" to schemeName(keymap.scheme)) else "A name for the copy".loc,
                focusRequester = focus, onEscape = { naming = null },
            )
        } else {
            Label("Keys by".loc, Modifier.padding(end = 8.dp), style = Theme.type.small, color = Theme.colors.textMuted)
            Dropdown(keymap.scheme, keymap.schemes, ::schemeName, { keymap.choose(it); onNote("Keys now by {scheme}.".loc("scheme" to schemeName(it))) }, Modifier.weight(1f).testTag("scheme"))
            IconButton(Icons.Duplicate, "Copy this scheme under a name of its own, to change it there".loc, Modifier.testTag("scheme copy")) { typed = ""; naming = "copy" }
            IconButton(Icons.Rename, if (keymap.shipped) "{scheme} is shipped and keeps its name".loc("scheme" to schemeName(keymap.scheme)) else "Rename this scheme".loc, Modifier.testTag("scheme rename"), enabled = !keymap.shipped) { typed = keymap.scheme; naming = "rename" }
            IconButton(Icons.Trash, if (keymap.shipped) "{scheme} is shipped and stays".loc("scheme" to schemeName(keymap.scheme)) else "Remove this scheme".loc, Modifier.testTag("scheme remove"), enabled = !keymap.shipped) {
                gone = keymap.remove()
                onNote("Scheme removed; the standard keys are in use again.".loc)
            }
            gone?.let { removed -> IconButton(Icons.Undo, "Put {scheme} back".loc("scheme" to removed.name), Modifier.testTag("scheme restore")) { keymap.restore(removed); gone = null; onNote("{scheme} is back.".loc("scheme" to removed.name)) } }
        }
    }
}

/** A scheme's name as the page shows it: the standard one's in the language shown, the person's own as they wrote it. */
private fun schemeName(scheme: String): String = if (scheme == Keymap.STANDARD) scheme.loc else scheme

/** What a keys row edits: a command or a tab's or tool's own action, which the page treats alike. */
class KeyEntry(
    val id: String,
    val title: String,
    val explains: String,
    val chords: List<String>,
    val changed: Boolean,
    val defaults: String,
    /** Gives it [chord] in place of its keys; says what that did. */
    val assign: (KeyChord) -> String,
    /** Leaves it without keys; says so. */
    val clear: () -> String,
    /** Gives it its own keys back; says so. */
    val reset: () -> String,
    /** Where its keys act, and a way to change that, for the commands, whose keys may be limited to a scope. */
    val where: KeyScope? = null,
    val setWhere: ((KeyScope) -> String)? = null,
    /** The scopes [setWhere] can choose among. */
    val scopes: List<KeyScope> = emptyList(),
    /** What the page calls a scope of [scopes], in the program it is in ([KeyScope.title]). */
    val scopeTitle: (KeyScope) -> String = { it.title(null) },
    /** Of [chords], those the system keeps for itself, each with what it does with it: shown so, as they never reach the program. */
    val held: Map<String, String> = emptyMap(),
    /** How a chord reads on this system ([Keymap.text]). */
    val text: (KeyChord) -> String = { it.toString() },
    /**
     * For a key of a context that may act in scopes of its own ([KeyDeclaration.scopes]): the scopes offered, each a
     * toggle, those it acts in ([acting]), and turning one on or off ([toggle]), which says what that did.
     */
    val offered: List<KeyScope> = emptyList(),
    val acting: Set<KeyScope> = emptySet(),
    val toggle: ((KeyScope) -> String)? = null,
)

/** Of [chords], those [keymap] says the system keeps, as text, each with what the system does with it. */
private fun heldOf(chords: List<KeyChord>, keymap: Keymap<*>): Map<String, String> =
    chords.mapNotNull { chord -> keymap.held[chord]?.let { keymap.text(chord) to it } }.toMap()

/** What a note adds where [chord], just given, is one the system keeps: that it will not reach the program. */
private fun heldNote(chord: KeyChord, keymap: Keymap<*>): String =
    keymap.held[chord]?.let { " " + "The system keeps {keys} for {use}, so it will not reach the program.".loc("keys" to keymap.text(chord), "use" to it) } ?: ""

/** The keys page's row for [command], bound by [keymap]. */
fun commandEntry(command: KeyCommand, keymap: Keymap<*>, mainView: String?) = KeyEntry(
    command.id, command.title.loc, command.explains.loc, keymap.chords(command).map(keymap::text), keymap.isChanged(command),
    keymap.defaultsOf(command).joinToString("  ") { keymap.text(it) }.ifEmpty { "none".loc },
    assign = { chord -> assigned(keymap.text(chord), command.title.loc, keymap.assign(command, chord)?.let { it.title.loc to keymap.label(it) }) + heldNote(chord, keymap) },
    clear = { keymap.clear(command); "“{command}” has no keys now.".loc("command" to command.title.loc) },
    reset = { keymap.reset(command); reset(command.title.loc, keymap.label(command)) },
    // Where the program's commands can act in more than one scope, which one this one's keys act in.
    where = if (keymap.scopes.size > 1) keymap.scopesOf(command).minBy { keymap.scopes.indexOf(it).takeIf { at -> at >= 0 } ?: Int.MAX_VALUE } else null,
    setWhere = if (keymap.scopes.size > 1) { scope ->
        keymap.scope(command, setOf(scope))
        "“{command}” keys act {where}.".loc("command" to command.title.loc, "where" to scope.within(mainView))
    } else null,
    scopes = keymap.scopes,
    scopeTitle = { it.title(mainView) },
    held = heldOf(keymap.chords(command), keymap),
    text = keymap::text,
)

/** The keys page's row for [action], one of [among], its context's keys, bound by [keymap]. */
fun actionEntry(action: KeyDeclaration, keymap: Keymap<*>, among: List<KeyDeclaration>, mainView: String? = null) = KeyEntry(
    action.key, action.title.loc, action.explains.loc, keymap.chords(action).map(keymap::text), keymap.isChanged(action),
    keymap.defaultsOf(action).joinToString("  ") { keymap.text(it) }.ifEmpty { "none".loc },
    assign = { chord -> assigned(keymap.text(chord), action.title.loc, keymap.assign(action, chord, among)?.let { it.title.loc to keymap.label(it) }) + heldNote(chord, keymap) },
    clear = { keymap.clear(action); "“{command}” has no keys now.".loc("command" to action.title.loc) },
    reset = { keymap.reset(action); reset(action.title.loc, keymap.label(action)) },
    held = heldOf(keymap.chords(action), keymap),
    text = keymap::text,
    scopeTitle = { it.title(mainView) },
    // Where its keys may act in more than one scope, toggled each on its own; at least one stays on.
    offered = if (action.scopes.size > 1) action.scopes else emptyList(),
    acting = keymap.scopesOf(action),
    toggle = if (action.scopes.size > 1) { scope ->
        val now = keymap.scopesOf(action)
        val next = if (scope in now) now - scope else now + scope
        if (next.isEmpty()) {
            "“{command}” keys act {where} until another place is chosen for them.".loc("command" to action.title.loc, "where" to scope.within(mainView))
        } else {
            keymap.scope(action, next, among)
            "“{command}” keys act {where}.".loc("command" to action.title.loc, "where" to listed(action.scopes.filter { it in next }.map { it.within(mainView) }))
        }
    } else null,
)

/** What a note says where [keys] now run [command]: taken from [previous] (its title and the keys it keeps) where another had them. */
private fun assigned(keys: String, command: String, previous: Pair<String, String?>?): String = when {
    previous == null -> "{keys} now runs “{command}”.".loc("keys" to keys, "command" to command)
    previous.second == null -> "{keys} now runs “{command}”, not “{previous}”, which has no keys now.".loc("keys" to keys, "command" to command, "previous" to previous.first)
    else -> "{keys} now runs “{command}”, not “{previous}”, which has only {left}.".loc("keys" to keys, "command" to command, "previous" to previous.first, "left" to previous.second)
}

/** What a note says where [command] has its own keys back, [keys] (none where null). */
private fun reset(command: String, keys: String?): String =
    if (keys == null) "“{command}” runs from no keys again.".loc("command" to command) else "“{command}” runs from {keys} again.".loc("command" to command, "keys" to keys)

/** Whether [action] is one [query] looks for, as [matches] does for a command. */
private fun matches(action: KeyDeclaration, keymap: Keymap<*>, query: String): Boolean {
    val wanted = query.trim()
    if (wanted.isEmpty()) return true
    return action.title.loc.contains(wanted, ignoreCase = true) || action.explains.loc.contains(wanted, ignoreCase = true) ||
        keymap.chords(action).any { it.toString().contains(wanted, ignoreCase = true) || keymap.text(it).contains(wanted, ignoreCase = true) }
}

/** One row of the page: what it does, its keys, which a click captures anew, and leaving it without keys or as it started. */
@Composable
private fun KeyRow(
    entry: KeyEntry,
    capturing: Boolean,
    onCapture: (String?) -> Unit,
    onPressed: (KeyChord) -> Unit,
    onNote: (String) -> Unit,
) {
    val chords = entry.chords
    val changed = entry.changed
    val focus = remember { FocusRequester() }
    // Leaving a command without keys is offered on the row under the pointer, and going back to its own keys on a
    // changed row: neither crowds every row, and each keeps its place, so nothing moves as the pointer passes.
    val hover = rememberHover()
    val pointed = hover.hovered
    // The keys pressed so far while capturing: Enter keeps them, a second key makes a two-key chord of them, as VS Code's
    // keyboard shortcuts editor does; a modifier tapped twice (Double Shift) is kept at once.
    var recorded by remember { mutableStateOf<KeyChord?>(null) }
    val taps = remember { DoubleTaps() }
    val since = remember { kotlin.time.TimeSource.Monotonic.markNow() }
    LaunchedEffect(capturing) {
        recorded = null
        if (capturing) focus.requestFocus()
    }
    androidx.compose.runtime.DisposableEffect(capturing) {
        if (capturing) KeyRecording.active = true
        onDispose { if (capturing) KeyRecording.active = false }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = Metrics.rowHeight + 2.dp).hoverable(hover.source).padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
        // Its name as the menus call it, on a second line where one is too short for it, and what it does in a tooltip.
        Tip(entry.explains, Modifier.weight(1f)) {
            Label(entry.title, color = if (changed) Theme.colors.text else Theme.colors.textSecondary, maxLines = 2)
        }
        Spacer(Modifier.width(8.dp))
        val edge = if (capturing) Theme.colors.accent else Theme.colors.border
        val heldTip = entry.held.entries.joinToString("") { (keys, use) -> "\n" + "{keys} never reaches the program: the system keeps it for {use}.".loc("keys" to keys, "use" to use) }
        Tip(if (capturing) "Press the keys for it, then Enter; a second key after them makes a two-key chord. Escape keeps what it had".loc else "Click, then press the keys for it".loc + heldTip) {
            Box(
                Modifier.width(KEYS).heightIn(min = Metrics.fieldHeight).clip(Shape).background(Theme.colors.field).border(1.dp, edge, Shape)
                    .focusRequester(focus)
                    .onFocusChanged { if (!it.isFocused && capturing) onCapture(null) }
                    .onPreviewKeyEvent { event ->
                        if (!capturing) return@onPreviewKeyEvent false
                        tapOf(taps, event, since.elapsedNow().inWholeMilliseconds)?.let { tap ->
                            onPressed(tap)
                            return@onPreviewKeyEvent true
                        }
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                        val chord = chordOf(event) ?: return@onPreviewKeyEvent true
                        val first = recorded
                        // Escape alone gives up, and Enter alone keeps the keys pressed; with modifiers each is a chord like any other.
                        when {
                            chord == KeyChord(KeyCodes.ESCAPE) -> onCapture(null)
                            chord == KeyChord(KeyCodes.ENTER) && first != null -> onPressed(first)
                            first == null -> recorded = chord
                            else -> onPressed(first.copy(then = chord))
                        }
                        true
                    }
                    // Clickable is focusable too: the focus requester and the key handler above reach it.
                    .clickable { onCapture(if (capturing) null else entry.id) }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (capturing || chords.isEmpty()) {
                    val pressed = recorded
                    val prompt = if (pressed != null) "{keys}, then Enter or a second key".loc("keys" to entry.text(pressed)) else "Press the keys…".loc
                    Label(if (capturing) prompt else "None".loc, color = if (capturing) Theme.colors.accent else Theme.colors.textMuted, maxLines = 2)
                } else {
                    // Keys the system keeps are struck through: they are bound, and never arrive. Those that do not fit beside
                    // the first, their names longer in some languages, go on a line below, and the row grows.
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (keys in chords) {
                            val held = keys in entry.held
                            Label(
                                keys, Modifier.testTag("keys ${entry.id} $keys"),
                                style = if (held) Theme.type.body.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough) else Theme.type.body,
                                color = if (held) Theme.colors.textMuted else Theme.colors.text, maxLines = 2,
                            )
                        }
                    }
                }
            }
        }
        entry.setWhere?.let { set ->
            Spacer(Modifier.width(4.dp))
            Tip("Where its keys act: a scope's keys win over the same keys bound everywhere".loc) {
                Dropdown(entry.where!!, entry.scopes, entry.scopeTitle, { onNote(set(it)) }, Modifier.width(WHERE).testTag("where ${entry.id}"))
            }
        }
        entry.toggle?.let { toggle ->
            Spacer(Modifier.width(4.dp))
            // A toggle a scope, in the order declared: those its keys act in shown chosen.
            Row(Modifier.width(WHERE), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                for (scope in entry.offered) {
                    IconButton(
                        (scope as? ShownKeyScope)?.icon ?: Icons.Keyboard, entry.scopeTitle(scope), Modifier.testTag("scope ${entry.id} ${scope.id}"),
                        selected = scope in entry.acting, size = SCOPE_TOGGLE,
                    ) { onNote(toggle(scope)) }
                }
            }
        }
        val clearable = pointed && chords.isNotEmpty()
        IconButton(
            Icons.Close, if (clearable) "Leave it without keys; its menu still runs it".loc else null,
            Modifier.alpha(if (clearable) 1f else 0f), size = 20.dp, enabled = clearable, tint = Theme.colors.textMuted,
        ) {
            onNote(entry.clear())
        }
        IconButton(
            Icons.Reset, if (changed) "Back to its own keys, {keys}".loc("keys" to entry.defaults) else null,
            Modifier.alpha(if (changed) 1f else 0f), size = 20.dp, enabled = changed, tint = Theme.colors.textMuted,
        ) {
            onNote(entry.reset())
        }
    }
}

/** The keys column of the keyboard page. */
private val KEYS = 170.dp

/** The column that says where a command's keys act. */
private val WHERE = 170.dp

/** A scope's toggle on a key's row: seven of them fill [WHERE]. */
private val SCOPE_TOGGLE = 22.dp

