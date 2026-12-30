package toolkit.appshell.keys

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Keycaps
import com.isycat.compose.ditto.KeyedText
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsPage
import com.isycat.compose.ditto.SettingsPageBody
import com.isycat.compose.ditto.SettingsSection
import toolkit.appshell.PreferencesPage
import toolkit.text.listed
import toolkit.appshell.LocalOneColumn
import toolkit.text.loc
import toolkit.ui.Dropdown
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.Metrics
import toolkit.ui.SearchField
import toolkit.ui.TextInput
import toolkit.ui.Theme
import toolkit.ui.Tip
import toolkit.ui.isAltGraph
import toolkit.ui.keyCaps

/**
 * Preferences' Keyboard page: every command with the keys that run it, by group, found by what it does or by its keys.
 * Clicking a command's keys takes the next ones pressed in their place, taking them from any other command that had
 * them, which the page then says; Escape leaves them as they were. A command can be left without keys, or put back to
 * its own. The modules' keys come after the commands, under the headings they give ([KeyDeclaration.heading]) or in a
 * section for each module of [sections], whether or not anything of it is open; [local] are the keys of the tab or tool in front, of its own; [mainView] is what the program calls its
 * main view, where keys act in [KeyScope.VIEW] ("the environment view"), null for none.
 */
fun keyboardPreferences(
    keymap: Keymap<*>, local: List<KeyAction> = emptyList(), sections: List<KeySection> = emptyList(), mainView: String? = null,
): PreferencesPage = PreferencesPage("Keyboard", Icons.Keyboard, "Which keys run which commands", "keyboard", pages = emptyList(), settings = { page -> keyboardSettings(page, keymap, local, sections, mainView) })

/** [keyboardPreferences]' page by itself, for a program that shows it in a place of its own. */
@Composable
fun KeyboardPage(
    keymap: Keymap<*>, modifier: Modifier, local: List<KeyAction> = emptyList(), sections: List<KeySection> = emptyList(), mainView: String? = null,
) {
    val page = remember(keymap, local, sections, mainView) { keyboardPreferences(keymap, local, sections, mainView) }
    SettingsPageBody(page.settings(page), modifier)
}

@Composable
private fun keyboardSettings(page: PreferencesPage, keymap: Keymap<*>, local: List<KeyAction>, sections: List<KeySection>, mainView: String?): SettingsPage {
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
    fun row(entry: KeyEntry, group: String = "") = Setting(
        entry.title, entry.explains, entry.chords, group = group,
        row = { pointed ->
            KeyRow(
                entry, capturing == entry.id, pointed,
                onCapture = { capturing = it },
                onPressed = { chord -> capturing = null; note = entry.assign(chord) },
                onNote = { note = it },
            )
        },
    )
    val commands = keymap.commands.filter { matches(it, keymap, query) }.groupBy { it.heading }
    // The modules' own keys, each module in a section of its own, by the tab or tool they act in, as rebindable
    // as any command: the same keys may do one thing in one module's context and another in another's.
    val all = modules.flatMap { it.keys }
    // By heading, a module's keys that give one among the commands under the same: "View" is one section, whoever adds to it.
    val headed = LinkedHashMap<String, MutableList<Pair<KeyEntry, String>>>()
    for (heading in keymap.commands.map { it.heading }.distinct()) commands[heading]?.let { found ->
        headed.getOrPut(heading.loc) { ArrayList() } += found.map { commandEntry(it, keymap, mainView) to "" }
    }
    for (section in modules) for ((heading, keys) in section.keys.filter { matches(it, keymap, query) }.groupBy { it.heading }) {
        val contexts = keys.groupBy { it.context }
        headed.getOrPut(heading.ifEmpty { section.title }.loc) { ArrayList() } += contexts.flatMap { (context, actions) ->
            // A context named as its module is needs no heading of its own.
            val group = if (contexts.size > 1 || context.title != section.title) context.title.loc else ""
            actions.map { actionEntry(it, keymap, all, mainView) to group }
        }
    }
    val shown = headed.map { (heading, entries) ->
        // Of one name under one heading, as a tool and a sketch's: each says where its keys act, where nothing says what it does.
        val twice = entries.groupBy { (entry, group) -> entry.title to group }.values.filter { it.size > 1 }.flatten()
        for ((entry) in twice) if (entry.explains.isEmpty()) entry.apart = entry.acts
        SettingsSection(heading, entries.map { (entry, group) -> row(entry, group) }, list = true)
    }
    return page.settingsPage(
        shown, changed = keymap.changed,
        onReset = {
            keymap.resetAll()
            capturing = null
            note = "Every command has its own keys again.".loc
        },
        top = {
            SearchField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = "Find a command, or keys such as Ctrl+D".loc)
            SchemeRow(keymap, onNote = { note = it })
            Label(
                note ?: "Click a command's keys, then press the ones you want for it; Escape keeps them as they were.".loc,
                style = Theme.type.small, color = if (note != null) Theme.colors.accent else Theme.colors.textMuted, maxLines = 2,
            )
            if (shown.isEmpty()) Label("No command does “{query}” or runs from those keys.".loc("query" to query), Modifier.padding(top = 12.dp), color = Theme.colors.textMuted)
        },
    )
}

/** Whether [command] is one [query] looks for: by what it does, or by the keys that run it. */
private fun matches(command: KeyCommand, keymap: Keymap<*>, query: String): Boolean {
    val wanted = query.trim()
    if (wanted.isEmpty()) return true
    return command.title.loc.contains(wanted, ignoreCase = true) || command.explains.loc.contains(wanted, ignoreCase = true) ||
        keymap.chords(command).any { it.toString().contains(wanted, ignoreCase = true) || keymap.text(it).contains(wanted, ignoreCase = true) || it.named(keymap.mac).contains(wanted, ignoreCase = true) }
}

/** The scheme in use, chosen among the standard one, the shipped presets and the person's own, copied, renamed or removed (put back where it was by mistake). */
@Composable
private fun SchemeRow(keymap: Keymap<*>, onNote: (String) -> Unit) {
    var naming by remember { mutableStateOf<String?>(null) }
    var typed by remember { mutableStateOf("") }
    var gone by remember { mutableStateOf<Keymap.RemovedScheme?>(null) }
    val focus = remember { FocusRequester() }
    if (LocalOneColumn.current && naming == null) Label("Keys by".loc, Modifier.padding(top = 8.dp), color = Theme.colors.textMuted)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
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
            val oneColumn = LocalOneColumn.current
            if (!oneColumn) Label("Keys by".loc, Modifier.padding(end = 6.dp), color = Theme.colors.textMuted)
            Dropdown(keymap.scheme, keymap.schemes, ::schemeName, { keymap.choose(it); onNote("Keys now by {scheme}.".loc("scheme" to schemeName(it))) }, (if (oneColumn) Modifier.weight(1f) else Modifier.width(SCHEME)).testTag("scheme"))
            IconButton(DittoIcons.ContentCopy, "Copy this scheme under a name of its own, to change it there".loc, Modifier.testTag("scheme copy")) { typed = ""; naming = "copy" }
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

/**
 * The caps the chord is drawn in on a system, by the keys pressed one after another: Ctrl and K, then Ctrl and C. Its
 * [KeyChord.text] can't be taken apart at its spaces, as a key's own name may hold one, "Page Up".
 */
fun KeyChord.caps(mac: Boolean): List<List<String>> {
    val second = then
    return when {
        doubleTap -> text(mac).split(' ', limit = 2).map(::keyCaps)
        second == null -> listOf(keyCaps(text(mac)))
        else -> listOf(keyCaps(first.text(mac)), keyCaps(second.text(mac)))
    }
}

/** What a keys row edits: a command or a tab's or tool's own action, which the page treats alike. */
@Stable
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
) {
    /** The caps each of [chords] is drawn in, in their order; where it gives none, they are read from the text. */
    internal var caps: List<List<List<String>>> = emptyList()

    /** What stands under its name to tell it from another of the same name beside it. */
    internal var apart: String = ""

    /** Where its keys act now, in words: "In a sketch", "In a sketch and everywhere"; nothing where they act in one place alone. */
    internal var acts: String = ""
}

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
).also {
    it.caps = keymap.chords(command).map { chord -> chord.caps(keymap.mac) }
    it.acts = it.where?.title(mainView).orEmpty()
}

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
    // In one order on every row: a place's button stands under the same one of the row above.
    offered = if (action.scopes.size > 1) inOrder(action.scopes, keymap) else emptyList(),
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
).also {
    it.caps = keymap.chords(action).map { chord -> chord.caps(keymap.mac) }
    it.acts = listed(it.offered.filter { scope -> scope in it.acting }.mapIndexed { at, scope -> if (at == 0) scope.title(mainView) else scope.within(mainView) })
}

/** [scopes] as every row of the page shows them: a module's own, then the host's in [keymap]'s order, everywhere last. */
private fun inOrder(scopes: List<KeyScope>, keymap: Keymap<*>): List<KeyScope> =
    scopes.sortedBy { if (it == KeyScope.EVERYWHERE) Int.MAX_VALUE else keymap.scopes.indexOf(it) }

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
        keymap.chords(action).any { it.toString().contains(wanted, ignoreCase = true) || keymap.text(it).contains(wanted, ignoreCase = true) || it.named(keymap.mac).contains(wanted, ignoreCase = true) }
}

/**
 * One row of the page: what it does, its keys, which a click captures anew, where they act, and leaving it without keys
 * or as it started; under them, keys the system keeps for itself. While [pointed] it offers to leave it without keys.
 */
@Composable
private fun ColumnScope.KeyRow(
    entry: KeyEntry,
    capturing: Boolean,
    pointed: Boolean,
    onCapture: (String?) -> Unit,
    onPressed: (KeyChord) -> Unit,
    onNote: (String) -> Unit,
) {
    // Its name as the menus call it, on a second line where one is too short for it, and what it does under it.
    val name: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Label(entry.title, maxLines = 2)
            if (entry.explains.isNotEmpty()) Tip(entry.explains) { Label(entry.explains, style = Theme.type.small, color = Theme.colors.textMuted, maxLines = 1) }
            else if (entry.apart.isNotEmpty()) Label(entry.apart, style = Theme.type.small, color = Theme.colors.textMuted, maxLines = 1)
        }
    }
    val oneColumn = LocalOneColumn.current
    // Leaving a command without keys is offered on the row under the pointer, or in one column, where a finger points at
    // nothing, on every one, and going back to its own keys on a changed row: neither crowds every row, and each keeps
    // its place, so nothing moves as the pointer passes.
    val end: @Composable () -> Unit = {
        Row {
            val clearable = (pointed || oneColumn) && entry.chords.isNotEmpty()
            if (clearable || !oneColumn) IconButton(
                Icons.Close, if (clearable) "Leave it without keys; its menu still runs it".loc else null,
                Modifier.alpha(if (clearable) 1f else 0f), enabled = clearable,
            ) { onNote(entry.clear()) }
            if (entry.changed || !oneColumn) IconButton(
                Icons.Undo, if (entry.changed) "Back to its own keys".loc + "  (${entry.defaults})" else null,
                Modifier.alpha(if (entry.changed) 1f else 0f), enabled = entry.changed,
            ) { onNote(entry.reset()) }
        }
    }
    if (oneColumn) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            name(Modifier.weight(1f))
            end()
        }
        Keys(entry, capturing, Modifier.fillMaxWidth(), onCapture, onPressed)
        Where(entry, Modifier.fillMaxWidth(), onNote)
    } else Shared(
        { name(Modifier) }, { Keys(entry, capturing, Modifier, onCapture, onPressed) },
        if (entry.setWhere == null && entry.toggle == null) null else ({ Where(entry, Modifier, onNote) }), end,
    )
    for ((keys, use) in entry.held) Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(Icons.Warning, size = 14.dp, tint = Theme.colors.warning)
        KeyedText("The system keeps {keys} for {use}, so it will not reach the program.".loc("keys" to keys, "use" to use), style = Theme.type.small, color = Theme.colors.textMuted, keys = listOf(keys))
    }
}

/**
 * A row's parts on one line, or where that is narrower than [ONE_LINE] with its [keys] and [where] they act on a line under
 * its [name]: three keys and "Everywhere" have room for all of them on either.
 */
@Composable
private fun Shared(name: @Composable () -> Unit, keys: @Composable () -> Unit, where: (@Composable () -> Unit)?, end: @Composable () -> Unit) = Layout({
    Box(propagateMinConstraints = true) { name() }
    Box(propagateMinConstraints = true) { keys() }
    Box(propagateMinConstraints = true) { where?.invoke() }
    Box { end() }
}, Modifier.fillMaxWidth()) { parts, constraints ->
    val apart = 10.dp.roundToPx()
    val width = constraints.maxWidth
    val buttons = parts[3].measure(Constraints())
    fun wide(part: Int, room: Int) = parts[part].measure(Constraints.fixedWidth(room.coerceAtLeast(0)))
    if (width >= ONE_LINE.roundToPx()) {
        val room = width - buttons.width - 3 * apart
        val shares = listOf(NAME, KEYS, WHERE).map { (room * it / (NAME + KEYS + WHERE)).toInt() }
        val placed = shares.mapIndexed { part, room -> wide(part, room) } + buttons
        val height = placed.maxOf { it.height }
        layout(width, height) {
            var x = 0
            placed.forEachIndexed { at, part ->
                part.place(x, (height - part.height) / 2)
                x += (shares.getOrNull(at) ?: 0) + apart
            }
        }
    } else {
        val named = wide(0, width - buttons.width - apart)
        val first = maxOf(named.height, buttons.height)
        val keysWide = ((width - apart) * KEYS / (KEYS + WHERE)).toInt()
        val keyed = wide(1, keysWide)
        val acting = wide(2, width - apart - keysWide)
        val second = maxOf(keyed.height, acting.height)
        val under = first + 6.dp.roundToPx()
        layout(width, under + second) {
            named.place(0, (first - named.height) / 2)
            buttons.place(width - buttons.width, (first - buttons.height) / 2)
            keyed.place(0, under + (second - keyed.height) / 2)
            acting.place(keysWide + apart, under + (second - acting.height) / 2)
        }
    }
}

/** Where [entry]'s keys act, chosen, or toggled a scope each; nothing where they act in one place alone. */
@Composable
private fun Where(entry: KeyEntry, modifier: Modifier, onNote: (String) -> Unit) {
    entry.setWhere?.let { set ->
        Tip("Where its keys act: a scope's keys win over the same keys bound everywhere".loc, modifier) {
            Dropdown(entry.where!!, entry.scopes, entry.scopeTitle, { onNote(set(it)) }, Modifier.fillMaxWidth().testTag("where ${entry.id}"))
        }
    }
    entry.toggle?.let { toggle ->
        // A toggle a scope, in the order declared: those its keys act in shown chosen.
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            for (scope in entry.offered) {
                IconButton(
                    (scope as? ShownKeyScope)?.icon ?: Icons.Keyboard, entry.scopeTitle(scope), Modifier.testTag("scope ${entry.id} ${scope.id}"),
                    selected = scope in entry.acting, size = SCOPE_TOGGLE,
                ) { onNote(toggle(scope)) }
            }
        }
    }
}

/** [entry]'s keys, each a keycap; [capturing], the next ones pressed. */
@Composable
private fun Keys(entry: KeyEntry, capturing: Boolean, modifier: Modifier, onCapture: (String?) -> Unit, onPressed: (KeyChord) -> Unit) {
    val focus = remember { FocusRequester() }
    // The keys pressed so far while capturing: Enter keeps them, a second key makes a two-key chord of them, as VS Code's
    // keyboard shortcuts editor does; a modifier tapped twice (Double Shift) is kept at once.
    var recorded by remember { mutableStateOf<KeyChord?>(null) }
    // One tapped once is recorded as it is let go, as nothing else was pressed with it.
    val taps = remember { DoubleTaps() }
    val holds = remember { ModifierHolds() }
    val since = remember { kotlin.time.TimeSource.Monotonic.markNow() }
    LaunchedEffect(capturing) {
        recorded = null
        holds.left()
        if (capturing) focus.requestFocus()
    }
    androidx.compose.runtime.DisposableEffect(capturing) {
        if (capturing) KeyRecording.active = true
        onDispose { if (capturing) KeyRecording.active = false }
    }
    Tip(if (capturing) "Press the keys for it, then Enter; a second key after them makes a two-key chord. Escape keeps what it had".loc else "Click, then press the keys for it".loc, modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = maxOf(Metrics.fieldHeight, Ditto.sizes.control)).background(Theme.colors.field, FIELD)
                .then(if (capturing) Modifier.border(2.dp, Theme.colors.accent, FIELD) else Modifier)
                .focusRequester(focus)
                .onFocusChanged { if (!it.isFocused && capturing) onCapture(null) }
                .onPreviewKeyEvent { event ->
                    if (!capturing) return@onPreviewKeyEvent false
                    tapOf(taps, event, since.elapsedNow().inWholeMilliseconds)?.let { tap ->
                        onPressed(tap)
                        return@onPreviewKeyEvent true
                    }
                    if (event.type == KeyEventType.KeyDown || event.type == KeyEventType.KeyUp) {
                        holds.key(event.key.code, event.type == KeyEventType.KeyDown, modifiersOf(event), event.isAltGraph) { alone ->
                            KeyHold { if (recorded?.loneModifier != false) recorded = alone }
                        }
                    }
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                    val chord = chordOf(event) ?: return@onPreviewKeyEvent true
                    val first = recorded
                    // Escape alone gives up, and Enter alone keeps the keys pressed; with modifiers each is a chord like any other.
                    when {
                        chord == KeyChord(KeyCodes.ESCAPE) -> onCapture(null)
                        chord == KeyChord(KeyCodes.ENTER) && first != null -> onPressed(first)
                        first == null || first.loneModifier -> recorded = chord
                        else -> onPressed(first.copy(then = chord))
                    }
                    true
                }
                // Clickable is focusable too: the focus requester and the key handler above reach it.
                .clip(FIELD).clickable { onCapture(if (capturing) null else entry.id) }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            if (capturing) {
                val pressed = recorded
                Icon(Icons.Keyboard, size = 14.dp, tint = Theme.colors.accent)
                val said = when {
                    pressed == null -> "Press the keys…".loc
                    pressed.loneModifier -> "{keys}, then Enter".loc("keys" to entry.text(pressed))
                    else -> "{keys}, then Enter or a second key".loc("keys" to entry.text(pressed))
                }
                KeyedText(said, style = Theme.type.body, color = Theme.colors.accent, keys = listOfNotNull(pressed?.let(entry.text), "Enter"))
            } else if (entry.chords.isEmpty()) {
                Label("None".loc, color = Theme.colors.textMuted)
            } else {
                // Those that do not fit beside the first, their names longer in some languages, go on a line below, and
                // the row grows, as it does for a chord of two keys, which breaks between them.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    for ((at, keys) in entry.chords.withIndex()) FlowRow(
                        Modifier.testTag("keys ${entry.id} $keys").clearAndSetSemantics { text = AnnotatedString(keys) },
                        Arrangement.spacedBy(6.dp), Arrangement.spacedBy(3.dp),
                    ) {
                        // Keys the system keeps are struck through: they are bound, and never arrive.
                        for (caps in entry.caps.getOrNull(at) ?: keys.split(' ').map(::keyCaps)) Keycaps(caps, refused = keys in entry.held)
                    }
                }
            }
        }
    }
}

/** How a row shares its width: what the command does, its keys, and where they act. */
private const val NAME = 258f
private const val KEYS = 214f
private const val WHERE = 178f

/** Narrower than this a row takes two lines. */
private val ONE_LINE = 540.dp

/** How wide the choice of a scheme is. */
private val SCHEME = 240.dp

/** A scope's toggle on a key's row. */
private val SCOPE_TOGGLE = 22.dp

private val FIELD = RoundedCornerShape(8.dp)
