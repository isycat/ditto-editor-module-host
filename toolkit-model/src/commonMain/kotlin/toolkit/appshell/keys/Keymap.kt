package toolkit.appshell.keys

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import toolkit.text.SourceText
import toolkit.text.loc

/**
 * Which chords run which commands: each command's defaults, unless the person chose others in the preferences. Only
 * what differs from the defaults is kept, through [write], as lines such as "duplicate = Ctrl+Shift+D", which [read]
 * gives back as the program starts. A chord runs one command: given to one, it leaves whichever had it.
 *
 * Contexts' own actions ([KeyAction]) are kept alike, as "clip/keep-other = K". Within a context a chord runs one
 * action; across contexts, and between a context and the program's commands, it may run one in each, the context's
 * heard first while it is in front ([action]).
 *
 * Every program reads and writes the one keymap file ([PersonKeymap]): a program's [commands] are its own,
 * and the lines of commands only others have are kept as read, so a key the person gives a code editor command in the
 * IDE holds in the editor too.
 */
class Keymap<C : KeyCommand>(
    commands: List<C>,
    private val read: () -> String? = { null },
    private val write: (String) -> Unit = {},
    /** Whether the system is macOS: its own defaults where they differ ([KeyCommand.macDefaults]), and Cmd and Option for Ctrl and Alt. */
    val mac: Boolean = systemIsMac,
    /** Where the program's commands' keys can act, most particular first; the keys page offers a choice where there is more than one. */
    val scopes: List<KeyScope> = listOf(KeyScope.EVERYWHERE),
    /** Shipped schemes beside the standard one, as other programs bind the keys ([KeyPreset]), for this system. */
    val presets: List<KeyPreset> = emptyList(),
    /**
     * The program's own keys for commands and actions declared elsewhere (its modules', the shared ones), by command id or
     * action key, for this system: its standard scheme binds them so in place of their declared defaults, and they are
     * what a reset gives back. In the file, only keys that differ from these are written, so each program sharing it
     * keeps its own standard keys for what the person left as it was.
     */
    private val standard: Map<String, List<KeyChord>> = emptyMap(),
) {
    /** The program's own commands, in the order the keys page lists them. */
    var commands: List<C> = commands
        private set
    private val byId: Map<String, C> get() = commands.associateBy { it.id }
    private val presetsByName: Map<String, KeyPreset> = presets.associateBy { it.name }

    /**
     * Whether the person has no keymap file yet: the program's first start for them, when the program asks which keys
     * they want ([startWith]).
     */
    val firstStart: Boolean = read() == null

    /** Whether the program asks which keys the person wants ([startWith]): on its [firstStart], where it has [presets], until a scheme is chosen. */
    var asking: Boolean by mutableStateOf(firstStart && presets.isNotEmpty())
        private set

    /** The scheme the keys are bound by now: [STANDARD], the shipped one, which is never changed, or one of the person's own. */
    var scheme: String by mutableStateOf(STANDARD)
        private set

    /** The person's other schemes, by name, in the order made. */
    private var others: Map<String, Bound> by mutableStateOf(emptyMap())

    /** A scheme's bindings that differ from the standard: chords by command id or action key ([KeyDeclaration.key]), commands' scopes by id. */
    private class Bound(val chords: Map<String, List<KeyChord>>, val scopes: Map<String, Set<KeyScope>>)

    /**
     * The scheme in use's chords that differ from the defaults, by command id or action key; those of commands and
     * actions this program does not have are kept too, as read.
     */
    private var chosen: Map<String, List<KeyChord>> by mutableStateOf(emptyMap())

    /**
     * Where keys act, for those the scheme in use sets apart from where they start: commands' by id, apart from
     * [KeyScope.EVERYWHERE]; contexts' actions' by key ([KeyDeclaration.key]), apart from the first scope each declares.
     */
    private var scoped: Map<String, Set<KeyScope>> by mutableStateOf(emptyMap())

    /**
     * The scheme in use's bindings as last read from or written to the file: what this program changed since is what a
     * save writes over the file as it stands then ([saveKeys]), so what another program wrote meanwhile is kept.
     */
    private var synced = Bound(emptyMap(), emptyMap())

    /**
     * Sections of the file named as one of the [presets]: another program's, which has no such preset and let the
     * person make a scheme of that name. Kept as read and written back, never shown here.
     */
    private var aside: Map<String, Bound> = emptyMap()

    /**
     * The scheme the file has in use where this program knows none of that name: a preset of another program's. Kept in
     * the file until the person chooses a scheme here; the standard keys hold here meanwhile.
     */
    private var elsewhere: String? = null

    init {
        take(read())
    }

    /**
     * Takes [without] out of [commands], before anything is keyed by them: no key runs them, and the keys page lists none.
     * Their lines in the file are kept, as those of another program's commands are.
     */
    fun leaveOut(without: Set<C>) {
        val ids = without.mapTo(HashSet()) { it.id }
        commands = commands.filter { it.id !in ids }
    }

    /** How often this program has changed the keys, read as state. */
    var changes: Int by mutableStateOf(0)
        private set

    /** Takes the keys as the file has them now, as where another program beside this one changed them ([changes]). */
    fun readAgain() = take(read())

    /** Takes the schemes [text], the file as it stands, holds. */
    private fun take(text: String?) {
        val (first, parsed) = schemesOf(text)
        scheme = first ?: STANDARD
        others = parsed.filterKeys { it != first }
        aside = sectionsOf(text).filterKeys { it in presetsByName }.mapValues { (_, body) -> parse(body) }
        elsewhere = text?.let(::inUseIn)?.takeIf { it != first && it != STANDARD }
        chosen = parsed[first]?.chords ?: presetsByName[first]?.chords ?: emptyMap()
        scoped = parsed[first]?.scopes ?: emptyMap()
        synced = Bound(chosen, scoped)
    }

    /** The name the `scheme = ` line of [text] gives. */
    private fun inUseIn(text: String): String? =
        text.lines().firstOrNull { it.trimStart().startsWith("scheme") && '=' in it && '/' !in it.substringBefore('=') }?.substringAfter('=')?.trim()?.takeIf { it.isNotEmpty() }

    /** The scheme [text] says is in use, if any, and every scheme of the person's it holds. */
    private fun schemesOf(text: String?): Pair<String?, Map<String, Bound>> {
        val sections = sectionsOf(text)
        val legacy = sections[""].orEmpty()
        val all = LinkedHashMap<String, String>()
        if (parse(legacy).chords.isNotEmpty()) all[MY_KEYS] = legacy
        for ((name, body) in sections) if (name.isNotEmpty()) all[name] = body
        val parsed = all.mapValues { (_, body) -> parse(body) }
        val wanted = text?.let(::inUseIn)
        val first = wanted?.takeIf { it in parsed || it in presetsByName } ?: MY_KEYS.takeIf { legacy.isNotBlank() && it in parsed && sections.size == 1 }
        return first to parsed.filterKeys { it !in presetsByName }
    }

    /** Every scheme: [STANDARD] first, then the [presets], then the person's, in the order made. */
    val schemes: List<String>
        get() = listOf(STANDARD) + presetsByName.keys + (if (shipped) emptyList() else listOf(scheme)) + others.keys

    /**
     * Whether the scheme in use is a shipped one, the standard or a preset, which a change leaves as it is and makes in
     * a copy of its own.
     */
    val shipped: Boolean get() = isShipped(scheme)

    private fun isShipped(name: String) = name == STANDARD || name in presetsByName

    /** What is wrong with [name] as a scheme's name, in plain words, or null where it will do. */
    fun nameProblem(name: String): String? = when {
        name.isBlank() -> "A scheme needs a name".loc
        name.any { it == '[' || it == ']' || it == '\n' } -> "A scheme's name has no brackets or line breaks".loc
        name.trim() in schemes || name.trim() in presetsByName -> "There is a scheme called {name} already".loc("name" to name.trim())
        else -> null
    }

    /** Binds the keys by the scheme named [name], one of [schemes]. */
    fun choose(name: String) {
        if (name == scheme || name !in schemes) return
        val stash = others.toMutableMap()
        if (!shipped) stash[scheme] = Bound(chosen, scoped)
        val next = stash.remove(name)
        elsewhere = null
        scheme = name
        others = stash
        chosen = next?.chords ?: presetsByName[name]?.chords ?: emptyMap()
        scoped = next?.scopes ?: emptyMap()
        save()
    }

    /**
     * Binds the keys by the scheme named [name] as the person's first choice ([firstStart]), and keeps the choice, the
     * standard one too, so the question is not asked again.
     */
    fun startWith(name: String) {
        // Another program asked as well and the person answered there: that answer stands.
        val now = read()
        if (now != null) {
            take(now)
            asking = false
            return
        }
        if (name == scheme || name !in schemes) save() else choose(name)
    }

    /** A new scheme named [name] with the keys of the one in use, which it takes over; says why not where it cannot. */
    fun copy(name: String): String? {
        nameProblem(name)?.let { return it }
        elsewhere = null
        val stash = others.toMutableMap()
        if (!shipped) stash[scheme] = Bound(chosen, scoped)
        others = stash
        scheme = name.trim()
        save()
        return null
    }

    /** Renames the scheme in use, one of the person's own, to [to]; says why not where it cannot. */
    fun rename(to: String): String? {
        if (shipped) return "A shipped scheme keeps its name".loc
        nameProblem(to)?.let { return it }
        scheme = to.trim()
        save()
        return null
    }

    /** Removes the scheme in use, one of the person's own; the standard one is bound again. Returns it as it was, for [restore]. */
    fun remove(): RemovedScheme? {
        if (shipped) return null
        elsewhere = null
        val gone = RemovedScheme(scheme, chosen, scoped)
        scheme = STANDARD
        chosen = emptyMap()
        scoped = emptyMap()
        save()
        return gone
    }

    /** Puts back a scheme [removed], chosen again, under its name or one near it where that is taken since. */
    fun restore(removed: RemovedScheme) {
        val name = generateSequence(removed.name) { "$it'" }.first { it !in schemes }
        copy(name)
        chosen = removed.chords
        scoped = removed.scopes
        save()
    }

    /** A scheme as it was when removed. */
    class RemovedScheme internal constructor(val name: String, internal val chords: Map<String, List<KeyChord>>, internal val scopes: Map<String, Set<KeyScope>>)

    /** The chords [command] has from the start on this system. */
    fun defaultsOf(command: KeyCommand): List<KeyChord> = standard[command.id] ?: if (mac) command.macDefaults ?: command.defaults else command.defaults

    /** The chords [action] has from the start in this program. */
    fun defaultsOf(action: KeyDeclaration): List<KeyChord> = keeperOf(action)?.defaultsOf(action) ?: standard[action.key] ?: action.defaults

    /** How [chord] reads on this system. */
    fun text(chord: KeyChord): String = chord.text(mac)

    /** Makes the scheme in use one of the person's own: changing the standard one is done in a copy of it. */
    private fun own() {
        if (!shipped) return
        // Another program made one of the person's schemes the one in use meanwhile: the change goes into that one.
        val (inUse, onDisk) = schemesOf(read())
        if (inUse != null && inUse in onDisk && !isShipped(inUse)) {
            scheme = inUse
            others = onDisk - inUse
        } else {
            copy(generateSequence(MY_KEYS) { "$it'" }.first { nameProblem(it) == null })
        }
    }

    /** Writes every scheme as this program holds them: after a scheme is chosen, made, renamed or removed. */
    private fun save() {
        asking = false
        write(buildString {
            append("# The keyboard shortcuts that differ from the standard scheme's, by scheme\n")
            val inUse = elsewhere ?: scheme
            if (inUse != STANDARD) append("scheme = ").append(inUse).append('\n')
            if (!shipped) append('[').append(scheme).append("]\n").append(format(chosen, scoped))
            for ((name, kept) in others + aside) append('[').append(name).append("]\n").append(format(kept.chords, kept.scopes))
        })
        synced = Bound(chosen, scoped)
        changes++
    }

    /**
     * Writes the keys changed here since the file was last read or written over the file as it stands now, where it
     * still has this scheme in use: every program shares it ([PersonKeymap]), so keys another program changed
     * meanwhile, as the editor while the IDE is open, are kept and taken up here too. Otherwise as [save].
     */
    private fun saveKeys() {
        val (inUse, onDisk) = schemesOf(read())
        val there = onDisk[scheme]
        if (inUse == scheme && there != null) {
            chosen = merged(there.chords, synced.chords, chosen)
            scoped = merged(there.scopes, synced.scopes, scoped)
            others = onDisk - scheme
        }
        aside = sectionsOf(read()).filterKeys { it in presetsByName }.mapValues { (_, body) -> parse(body) }
        save()
    }

    /** [now]'s changes from [before], made over [there]. */
    private fun <V> merged(there: Map<String, V>, before: Map<String, V>, now: Map<String, V>): Map<String, V> {
        val result = LinkedHashMap(there)
        for (key in before.keys + now.keys) {
            if (before[key] == now[key]) continue
            val value = now[key]
            if (value == null) result.remove(key) else result[key] = value
        }
        return result
    }

    /**
     * A scheme's lines: the program's commands in their order, then every other key (contexts' actions, other programs'
     * commands) by name, then the commands' scopes.
     */
    private fun format(chords: Map<String, List<KeyChord>>, scopes: Map<String, Set<KeyScope>>): String = buildString {
        fun line(key: String, kept: List<KeyChord>) = append(key).append(" = ").append(kept.joinToString(", ")).append('\n')
        for (command in commands) chords[command.id]?.let { line(command.id, it) }
        for ((key, kept) in chords.entries.filter { it.key !in byId }.sortedBy { it.key }) line(key, kept)
        val ordered = commands.mapNotNull { command -> scopes[command.id]?.let { command.id to it } } + scopes.entries.filter { it.key !in byId }.sortedBy { it.key }.map { it.key to it.value }
        for ((id, where) in ordered) append("scope.").append(id).append(" = ").append(KeyScope.written(where, this@Keymap.scopes)).append('\n')
    }

    /**
     * The bindings [text], one scheme's lines, gives: chords by command id or action key, as [format] writes them, and
     * scopes; lines it cannot read are passed over, and a command of this program's given its own defaults is left out.
     */
    private fun parse(text: String): Bound {
        val chords = LinkedHashMap<String, List<KeyChord>>()
        val scopes = LinkedHashMap<String, Set<KeyScope>>()
        for (line in text.lines()) {
            if (line.isBlank() || line.trimStart().startsWith('#') || '=' !in line) continue
            val key = line.substringBefore('=').trim()
            val value = line.substringAfter('=')
            if (key.isEmpty() || key == "scheme") continue
            if (key.startsWith("scope.")) {
                val where = KeyScope.read(value) ?: continue
                // A command acts everywhere unless kept otherwise; a context's key in the first scope it declares, so
                // its choice of everywhere is kept.
                val id = key.removePrefix("scope.")
                // A command acts only in the program's scopes: one it does not have (a typo, another program's) is passed over.
                val kept = if (id in byId) where.filterTo(LinkedHashSet()) { it in this.scopes } else where
                if (kept.isEmpty()) continue
                if (id !in byId || kept != setOf(KeyScope.EVERYWHERE)) scopes[id] = kept
                continue
            }
            // Chords are written apart by ", ": a key's own name may be a comma (Ctrl+,).
            val written = value.split(", ").map { it.trim() }.filter { it.isNotEmpty() }
            val read = written.mapNotNull(KeyChord::parse)
            // Nothing after = leaves the command without keys; keys none of which read leave it as it was.
            if (written.isNotEmpty() && read.isEmpty()) continue
            val command = byId[key]
            if (command != null && read == defaultsOf(command)) continue
            chords[key] = read
        }
        return Bound(chords, scopes)
    }

    /** Actions' keys kept in another keymap ([keepActionsIn]): each set of action keys with what gives that keymap. */
    private var kept: List<Pair<Set<String>, () -> Keymap<*>?>> = emptyList()

    /**
     * Keeps the actions whose keys are [keys] in the keymap [keeper] gives (read as state), where it gives one: their
     * chords are read from it and their changes made in it, as another program's keymap file holds them (a code
     * editor's keys kept with the code editor's own program). Where it gives none, they are this keymap's again.
     */
    fun keepActionsIn(keys: Set<String>, keeper: () -> Keymap<*>?) {
        // Once for each set of keys: settings several windows share are told the same keepers by each.
        kept = kept.filterNot { it.first == keys } + (keys to keeper)
    }

    /** The keymap [action]'s keys are kept in, where not this one. */
    private fun keeperOf(action: KeyDeclaration): Keymap<*>? =
        kept.firstOrNull { action.key in it.first }?.second?.invoke()?.takeIf { it !== this }

    /** The chords that run [action] now, the first the one menus and quick search show. */
    fun chords(action: KeyDeclaration): List<KeyChord> = keeperOf(action)?.chords(action)
        ?: chosen[action.key] ?: action.formerly?.let { chosen[it] } ?: defaultsOf(action)

    /** What menus write beside [action]: its first chord the system leaves to the program ([held]), as for a command. */
    fun label(action: KeyDeclaration): String? = chords(action).let { chords -> chords.firstOrNull { it !in held } ?: chords.firstOrNull() }?.let(::text)

    /**
     * The action among [active], the actions of the contexts in front, nearest first, that [pressed] runs; null for one
     * none of them takes, which then goes to the program's commands.
     */
    fun action(pressed: KeyChord, active: List<KeyAction>): KeyAction? = action(pressed, active, emptyList())

    /**
     * The action among [active], the actions of the contexts in front, nearest first, that [pressed] runs where the
     * scopes [on] are on now, most particular first: an action with scopes of its own ([KeyDeclaration.scopes]) only
     * where one it acts in ([scopesOf]) is on, and then before one acting wherever its context is in front, the one in
     * the most particular scope first; null for one none of them takes, which then goes to the program's commands.
     */
    fun action(pressed: KeyChord, active: List<KeyAction>, on: List<KeyScope>): KeyAction? {
        var best: KeyAction? = null
        var bestRank = Int.MAX_VALUE
        for (action in active) {
            if (pressed !in chords(action)) continue
            val rank = if (action.scopes.isEmpty()) on.size else scopesOf(action).minOf { on.indexOf(it).takeIf { at -> at >= 0 } ?: Int.MAX_VALUE }
            if (rank < bestRank) {
                best = action
                bestRank = rank
            }
        }
        return best
    }

    /**
     * Where [action]'s keys act within its context: as the scheme says, else the first scope it declares; none for keys
     * acting wherever their context is in front.
     */
    fun scopesOf(action: KeyDeclaration): Set<KeyScope> = when {
        action.scopes.isEmpty() -> emptySet()
        else -> keeperOf(action)?.scopesOf(action)
            ?: scoped[action.key]?.filter { it in action.scopes }?.toSet()?.takeIf { it.isNotEmpty() } ?: setOf(action.scopes.first())
    }

    /** Whether [a] and [b] can be pressed at once: in one context, where their scopes meet, or either has none. */
    private fun meet(a: KeyDeclaration, b: KeyDeclaration): Boolean =
        a.context == b.context && (a.scopes.isEmpty() || b.scopes.isEmpty() || scopesOf(a).any(scopesOf(b)::contains))

    /**
     * Makes [action]'s keys act in [where], at least one of the scopes it declares, taking its keys from any other of
     * [context], its context's keys, that has them there.
     */
    fun scope(action: KeyDeclaration, where: Set<KeyScope>, context: List<KeyDeclaration>) {
        require(where.isNotEmpty() && where.all { it in action.scopes }) { "keys act in scopes their key declares" }
        keeperOf(action)?.let { return it.scope(action, where, context) }
        own()
        scoped = if (where == setOf(action.scopes.first())) scoped - action.key else scoped + (action.key to where)
        val next = chosen.toMutableMap()
        for (other in context) {
            if (other.key == action.key || !meet(other, action)) continue
            val kept = chords(other).filter { it !in chords(action) }
            if (kept != chords(other)) next[other.key] = kept
        }
        keepActions(next, context + action)
    }

    /**
     * Gives [action] the chord [chord], in place of those it had, taking it from whichever of [context], the actions
     * of [action]'s context, had it; returns that one. The program's commands and other contexts keep it.
     */
    fun assign(action: KeyDeclaration, chord: KeyChord, context: List<KeyDeclaration>): KeyDeclaration? {
        keeperOf(action)?.let { return it.assign(action, chord, context) }
        val taken = context.filter { other -> other.key != action.key && meet(other, action) && chords(other).any { clash(it, chord) } }
        val next = chosen.toMutableMap()
        for (other in taken) next[other.key] = chords(other).filterNot { clash(it, chord) }
        val previous = taken.firstOrNull()
        next[action.key] = listOf(chord)
        keepActions(next, context + action)
        return previous
    }

    /** Leaves [action] with no chord. */
    fun clear(action: KeyDeclaration) {
        keeperOf(action)?.let { return it.clear(action) }
        keepActions(chosen + (action.key to emptyList()), listOf(action))
    }

    /** Gives [action] its defaults back. */
    fun reset(action: KeyDeclaration) {
        keeperOf(action)?.let { return it.reset(action) }
        own()
        scoped = scoped - action.key
        keepActions(chosen - action.key - listOfNotNull(action.formerly).toSet(), listOf(action))
    }

    /** Whether [action] runs from other chords than its defaults. */
    fun isChanged(action: KeyDeclaration): Boolean =
        keeperOf(action)?.isChanged(action) ?: (action.key in chosen || action.key in scoped || action.formerly?.let { it in chosen } == true)

    private fun keepActions(changed: Map<String, List<KeyChord>>, known: List<KeyDeclaration>) {
        own()
        // Chords kept under a key's former command id move to its own key as it changes.
        val next = changed.toMutableMap()
        for (action in known) next.remove(action.formerly ?: continue)?.let { if (action.key !in next) next[action.key] = it }
        val defaults = known.associate { it.key to defaultsOf(it) }
        chosen = next.filter { (key, chords) -> defaults[key]?.let { chords != it } ?: true }
        saveKeys()
    }

    /** The chords that run [command] now, the first the one menus show. */
    fun chords(command: KeyCommand): List<KeyChord> = chosen[command.id] ?: defaultsOf(command)

    /**
     * What menus write beside [command]: its first chord the system leaves to the program ([held]), or its first where
     * the system holds them all; nothing when none runs it.
     */
    fun label(command: KeyCommand): String? = chords(command).let { chords -> chords.firstOrNull { it !in held } ?: chords.firstOrNull() }?.let(::text)

    /**
     * The chords the system keeps for itself on this machine, which never reach the program, each with what the system
     * does with it ("the window menu"): shown for what they are on the keyboard page, and passed over in menus' labels
     * for a chord that works (UX-05). Learnt as the program starts ([learnHeld]), off the interface's
     * thread, while its menus may be composed ([toolkit.text.processStateOf]); none until then, and in tests.
     */
    var held: Map<KeyChord, String> by toolkit.text.processStateOf(emptyMap())

    /**
     * Asks [system] which of [asked]'s chords it keeps, with what it does with each, into [held]: every key a program
     * binds with every mix of Ctrl, Shift and Alt, so that one given to a command later is known too.
     */
    fun learnHeld(system: (asked: List<KeyChord>) -> Map<KeyChord, String>) {
        held = system(ASKED_KEYS.flatMap { key -> (0 until 8).map { mix -> KeyChord(key, mix and 1 != 0, mix and 2 != 0, mix and 4 != 0) } })
    }

    /**
     * Whether [pressed], one key, is the first of a two-key chord ([KeyChord.then]) that runs one of the program's
     * commands or one of [active]: the key after it then decides what runs.
     */
    fun startsChord(pressed: KeyChord, active: List<KeyAction> = emptyList()): Boolean =
        commands.any { command -> chords(command).any { it.then != null && it.first == pressed } } ||
            active.any { action -> chords(action).any { it.then != null && it.first == pressed } }

    /**
     * Whether [a] and [b] cannot both run something: the same chord, one key alone and a two-key chord it starts, which
     * takes that key first ([startsChord]), or a modifier key alone and its double tap, whose first tap is that key's.
     */
    private fun clash(a: KeyChord, b: KeyChord): Boolean = when {
        a == b -> true
        (a.then == null) == (b.then == null) || a.first != b.first -> false
        else -> a.loneModifier || b.loneModifier || !a.doubleTap && !b.doubleTap
    }

    /** Whether [chord] runs one of the program's commands. */
    fun runs(chord: KeyChord): Boolean = commands.any { chord in chords(it) }

    /** The command [pressed] runs, or null for one none does. */
    fun command(pressed: KeyChord, on: Set<KeyScope> = KeyScope.ALL): C? = commands
        .filter { command -> pressed in chords(command) && scopesOf(command).any(on::contains) }
        .minByOrNull { command -> scopesOf(command).filter(on::contains).minOf { rank(it) } }

    /** How particular [scope] is among the program's [scopes], the most first; a host scope it does not list among them as the host orders its own. */
    private fun rank(scope: KeyScope): Int = ranked.indexOf(scope).takeIf { it >= 0 } ?: Int.MAX_VALUE

    private val ranked: List<KeyScope> = KeyScope.entries.fold(scopes) { list, host ->
        if (host in list) {
            list
        } else {
            val after = KeyScope.entries.indexOf(host)
            val at = list.indexOfFirst { KeyScope.entries.indexOf(it) > after }.takeIf { it >= 0 } ?: list.size
            list.take(at) + host + list.drop(at)
        }
    }

    /** Where [command]'s keys act: as the scheme says, else everywhere. */
    fun scopesOf(command: KeyCommand): Set<KeyScope> = scoped[command.id] ?: setOf(KeyScope.EVERYWHERE)

    /** Whether [chord] runs [command] now, in any of the scopes [on]. */
    fun runs(command: KeyCommand, chord: KeyChord, on: Set<KeyScope>): Boolean = chord in chords(command) && scopesOf(command).any(on::contains)

    /** Makes [command]'s keys act in [where], at least one scope, taking its keys from any command that has them there. */
    fun scope(command: KeyCommand, where: Set<KeyScope>) {
        require(where.isNotEmpty()) { "keys act somewhere" }
        own()
        scoped = if (where == setOf(KeyScope.EVERYWHERE)) scoped - command.id else scoped + (command.id to where)
        val next = chosen.toMutableMap()
        for (other in commands) {
            if (other.id == command.id || scopesOf(other).none(where::contains)) continue
            val kept = chords(other).filter { it !in chords(command) }
            if (kept != chords(other)) next[other.id] = kept
        }
        keep(next)
    }

    /** The command [chord] runs now, or null. */
    fun owner(chord: KeyChord, within: Set<KeyScope> = KeyScope.ALL): C? =
        commands.firstOrNull { chord in chords(it) && scopesOf(it).any(within::contains) }

    /** Whether any command or action runs from other chords than its defaults, in this program or another. */
    val changed: Boolean get() = chosen.isNotEmpty() || scoped.isNotEmpty()

    /** Whether [command] runs from other chords than its defaults. */
    fun isChanged(command: KeyCommand): Boolean = command.id in chosen || command.id in scoped

    /** Gives [command] the chord [chord], in place of those it had, taking it from the command that had it; returns that one. */
    fun assign(command: KeyCommand, chord: KeyChord): C? {
        val taken = commands.filter { other -> other.id != command.id && chords(other).any { clash(it, chord) } && scopesOf(other).any(scopesOf(command)::contains) }
        val next = chosen.toMutableMap()
        for (other in taken) next[other.id] = chords(other).filterNot { clash(it, chord) }
        val previous = taken.firstOrNull()
        next[command.id] = listOf(chord)
        keep(next)
        return previous
    }

    /** Leaves [command] with no chord: only menus and buttons run it. */
    fun clear(command: KeyCommand) = keep(chosen + (command.id to emptyList()))

    /** Gives [command] its defaults back, taking them from any command that has them now. */
    fun reset(command: KeyCommand) {
        val next = chosen.toMutableMap()
        next.remove(command.id)
        for (other in commands) {
            if (other.id == command.id) continue
            val kept = chords(other).filter { it !in defaultsOf(command) }
            if (kept != chords(other)) next[other.id] = kept
        }
        keep(next)
    }

    /** Every command, and every context's action, back to its defaults, in every program that shares the keymap. */
    fun resetAll() {
        if (shipped) return
        scoped = emptyMap()
        keep(emptyMap())
    }

    /** Keeps [next] as the scheme's chords, those of the program's commands equal to their defaults left out. */
    private fun keep(next: Map<String, List<KeyChord>>) {
        fun isDefault(key: String, chords: List<KeyChord>) = byId[key]?.let { chords == defaultsOf(it) } ?: false
        if (shipped && next.filterNot { (key, chords) -> isDefault(key, chords) } == chosen.filterNot { (key, chords) -> isDefault(key, chords) }) return
        own()
        chosen = next.filterNot { (key, chords) -> isDefault(key, chords) }
        saveKeys()
    }

    companion object {
        /** The keys whose chords [learnHeld] asks the system about: those a command can be given. */
        private val ASKED_KEYS: List<Int> = (KeyCodes.A..KeyCodes.Z) + (KeyCodes.DIGIT_0..KeyCodes.DIGIT_9) + (KeyCodes.F1..KeyCodes.F12) + listOf(
            KeyCodes.SPACE, KeyCodes.TAB, KeyCodes.ENTER, KeyCodes.ESCAPE, KeyCodes.BACK_SPACE, KeyCodes.DELETE,
            KeyCodes.INSERT, KeyCodes.HOME, KeyCodes.END, KeyCodes.PAGE_UP, KeyCodes.PAGE_DOWN, KeyCodes.LEFT,
            KeyCodes.RIGHT, KeyCodes.UP, KeyCodes.DOWN, KeyCodes.COMMA, KeyCodes.PERIOD, KeyCodes.SLASH,
            KeyCodes.SEMICOLON, KeyCodes.EQUALS, KeyCodes.MINUS, KeyCodes.OPEN_BRACKET, KeyCodes.CLOSE_BRACKET,
            KeyCodes.BACK_SLASH, KeyCodes.BACK_QUOTE, KeyCodes.QUOTE, KeyCodes.PRINTSCREEN,
        )

        /** The shipped scheme's name: the keys every command starts with, which a change leaves as they are. */
        const val STANDARD: SourceText = "Standard"

        /** What a change to the standard scheme is kept in, until the person names it otherwise. */
        const val MY_KEYS = "My keys"

        /** The keymap file's text cut into schemes: what comes before any `[name]` line under "", then each scheme's lines by name. */
        fun sectionsOf(text: String?): Map<String, String> {
            val sections = LinkedHashMap<String, StringBuilder>()
            var current = ""
            sections[current] = StringBuilder()
            for (line in text.orEmpty().lines()) {
                val trimmed = line.trim()
                if (trimmed.length > 2 && trimmed.startsWith('[') && trimmed.endsWith(']')) {
                    current = trimmed.substring(1, trimmed.length - 1)
                    sections.getOrPut(current) { StringBuilder() }
                } else sections.getValue(current).append(line).append('\n')
            }
            return sections.mapValues { it.value.toString() }
        }
    }
}
