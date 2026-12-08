package toolkit.appshell.keys

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.awt.event.KeyEvent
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
    /** The program's own commands, in the order the keys page lists them. */
    val commands: List<C>,
    private val read: () -> String? = { null },
    private val write: (String) -> Unit = {},
    /** Whether the system is macOS: its own defaults where they differ ([KeyCommand.macDefaults]), and Cmd and Option for Ctrl and Alt. */
    val mac: Boolean = System.getProperty("os.name", "").contains("Mac", ignoreCase = true),
    /** Where the program's commands' keys can act, most particular first; the keys page offers a choice where there is more than one. */
    val scopes: List<KeyScope> = listOf(KeyScope.EVERYWHERE),
) {
    private val byId: Map<String, C> = commands.associateBy { it.id }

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

    /** Where commands' keys act, by id, for those the scheme in use sets apart from [KeyScope.EVERYWHERE]. */
    private var scoped: Map<String, Set<KeyScope>> by mutableStateOf(emptyMap())

    /**
     * The scheme in use's bindings as last read from or written to the file: what this program changed since is what a
     * save writes over the file as it stands then ([saveKeys]), so what another program wrote meanwhile is kept.
     */
    private var synced = Bound(emptyMap(), emptyMap())

    init {
        val (first, parsed) = schemesOf(read())
        scheme = first ?: STANDARD
        others = parsed.filterKeys { it != first }
        parsed[first]?.let { bound -> chosen = bound.chords; scoped = bound.scopes }
        synced = Bound(chosen, scoped)
    }

    /** The scheme [text] says is in use, if any, and every scheme it holds. */
    private fun schemesOf(text: String?): Pair<String?, Map<String, Bound>> {
        val sections = sectionsOf(text)
        val legacy = sections[""].orEmpty()
        val all = LinkedHashMap<String, String>()
        if (parse(legacy).chords.isNotEmpty()) all[MY_KEYS] = legacy
        for ((name, body) in sections) if (name.isNotEmpty()) all[name] = body
        val parsed = all.mapValues { (_, body) -> parse(body) }
        val wanted = text?.lines()?.firstOrNull { it.trimStart().startsWith("scheme") && '=' in it && '/' !in it.substringBefore('=') }?.substringAfter('=')?.trim()
        val first = wanted?.takeIf { it in parsed } ?: MY_KEYS.takeIf { legacy.isNotBlank() && it in parsed && sections.size == 1 }
        return first to parsed
    }

    /** Every scheme: [STANDARD] first, then the person's, in the order made. */
    val schemes: List<String>
        get() = listOf(STANDARD) + (if (scheme == STANDARD) emptyList() else listOf(scheme)) + others.keys

    /** Whether the scheme in use is the shipped one, which a change leaves as it is and makes in a copy of its own. */
    val shipped: Boolean get() = scheme == STANDARD

    /** What is wrong with [name] as a scheme's name, in plain words, or null where it will do. */
    fun nameProblem(name: String): String? = when {
        name.isBlank() -> "A scheme needs a name".loc
        name.any { it == '[' || it == ']' || it == '\n' } -> "A scheme's name has no brackets or line breaks".loc
        name.trim() in schemes -> "There is a scheme called {name} already".loc("name" to name.trim())
        else -> null
    }

    /** Binds the keys by the scheme named [name], one of [schemes]. */
    fun choose(name: String) {
        if (name == scheme || name !in schemes) return
        val stash = others.toMutableMap()
        if (scheme != STANDARD) stash[scheme] = Bound(chosen, scoped)
        val next = stash.remove(name)
        scheme = name
        others = stash
        chosen = next?.chords ?: emptyMap()
        scoped = next?.scopes ?: emptyMap()
        save()
    }

    /** A new scheme named [name] with the keys of the one in use, which it takes over; says why not where it cannot. */
    fun copy(name: String): String? {
        nameProblem(name)?.let { return it }
        val stash = others.toMutableMap()
        if (scheme != STANDARD) stash[scheme] = Bound(chosen, scoped)
        others = stash
        scheme = name.trim()
        save()
        return null
    }

    /** Renames the scheme in use, one of the person's own, to [to]; says why not where it cannot. */
    fun rename(to: String): String? {
        if (scheme == STANDARD) return "The standard scheme keeps its name".loc
        nameProblem(to)?.let { return it }
        scheme = to.trim()
        save()
        return null
    }

    /** Removes the scheme in use, one of the person's own; the standard one is bound again. Returns it as it was, for [restore]. */
    fun remove(): RemovedScheme? {
        if (scheme == STANDARD) return null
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
    fun defaultsOf(command: KeyCommand): List<KeyChord> = if (mac) command.macDefaults ?: command.defaults else command.defaults

    /** How [chord] reads on this system. */
    fun text(chord: KeyChord): String = chord.text(mac)

    /** Makes the scheme in use one of the person's own: changing the standard one is done in a copy of it. */
    private fun own() {
        if (scheme != STANDARD) return
        // Another program made one of the person's schemes the one in use meanwhile: the change goes into that one.
        val (inUse, onDisk) = schemesOf(read())
        if (inUse != null) {
            scheme = inUse
            others = onDisk - inUse
        } else {
            copy(generateSequence(MY_KEYS) { "$it'" }.first { nameProblem(it) == null })
        }
    }

    /** Writes every scheme as this program holds them: after a scheme is chosen, made, renamed or removed. */
    private fun save() {
        write(buildString {
            append("# The keyboard shortcuts that differ from the standard scheme's, by scheme\n")
            if (scheme != STANDARD) append("scheme = ").append(scheme).append('\n')
            if (scheme != STANDARD) append('[').append(scheme).append("]\n").append(format(chosen, scoped))
            for ((name, kept) in others) append('[').append(name).append("]\n").append(format(kept.chords, kept.scopes))
        })
        synced = Bound(chosen, scoped)
    }

    /**
     * Writes the keys changed here since the file was last read or written over the file as it stands now, where it
     * still has this scheme in use: every program shares it ([PersonKeymap]), so keys another program changed
     * meanwhile, as the editor while the IDE is open, are kept and taken up here too. Otherwise as [save].
     */
    private fun saveKeys() {
        val (inUse, onDisk) = schemesOf(read())
        if (inUse == scheme) {
            val there = onDisk.getValue(scheme)
            chosen = merged(there.chords, synced.chords, chosen)
            scoped = merged(there.scopes, synced.scopes, scoped)
            others = onDisk - scheme
        }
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
        for ((id, where) in ordered) append("scope.").append(id).append(" = ").append(KeyScope.written(where)).append('\n')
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
                if (where != setOf(KeyScope.EVERYWHERE)) scopes[key.removePrefix("scope.")] = where
                continue
            }
            val written = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val read = written.mapNotNull(KeyChord::parse)
            // Nothing after = leaves the command without keys; keys none of which read leave it as it was.
            if (written.isNotEmpty() && read.isEmpty()) continue
            val command = byId[key]
            if (command != null && read == defaultsOf(command)) continue
            chords[key] = read
        }
        return Bound(chords, scopes)
    }

    /** The chords that run [action] now, the first the one menus and quick search show. */
    fun chords(action: KeyDeclaration): List<KeyChord> = chosen[action.key] ?: action.formerly?.let { chosen[it] } ?: action.defaults

    /** What menus write beside [action]: its first chord the system leaves to the program ([held]), as for a command. */
    fun label(action: KeyDeclaration): String? = chords(action).let { chords -> chords.firstOrNull { it !in held } ?: chords.firstOrNull() }?.let(::text)

    /**
     * The action among [active], the actions of the contexts in front, nearest first, that [event] runs; null for one
     * none of them takes, which then goes to the program's commands.
     */
    fun action(event: KeyEvent, active: List<KeyAction>): KeyAction? = active.firstOrNull { action -> chords(action).any { it.matches(event) } }

    /**
     * Gives [action] the chord [chord], in place of those it had, taking it from whichever of [context], the actions
     * of [action]'s context, had it; returns that one. The program's commands and other contexts keep it.
     */
    fun assign(action: KeyDeclaration, chord: KeyChord, context: List<KeyDeclaration>): KeyDeclaration? {
        val previous = context.firstOrNull { it.key != action.key && it.context == action.context && chord in chords(it) }
        val next = chosen.toMutableMap()
        if (previous != null) next[previous.key] = chords(previous) - chord
        next[action.key] = listOf(chord)
        keepActions(next, context + action)
        return previous
    }

    /** Leaves [action] with no chord. */
    fun clear(action: KeyDeclaration) = keepActions(chosen + (action.key to emptyList()), listOf(action))

    /** Gives [action] its defaults back. */
    fun reset(action: KeyDeclaration) = keepActions(chosen - action.key - listOfNotNull(action.formerly).toSet(), listOf(action))

    /** Whether [action] runs from other chords than its defaults. */
    fun isChanged(action: KeyDeclaration): Boolean = action.key in chosen || action.formerly?.let { it in chosen } == true

    private fun keepActions(changed: Map<String, List<KeyChord>>, known: List<KeyDeclaration>) {
        own()
        // Chords kept under a key's former command id move to its own key as it changes.
        val next = changed.toMutableMap()
        for (action in known) next.remove(action.formerly ?: continue)?.let { next.putIfAbsent(action.key, it) }
        val defaults = known.associate { it.key to it.defaults }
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
     * for a chord that works (UX-05). Learnt as the program starts ([learnHeld]); none until then, and in tests.
     */
    var held: Map<KeyChord, String> by mutableStateOf(emptyMap())

    /**
     * Asks [system] which chords it keeps, into [held]: every key a program binds with every mix of Ctrl, Shift and Alt,
     * so that one given to a command later is known too.
     */
    fun learnHeld(system: toolkit.ui.host.SystemKeys) {
        val asked = ASKED_KEYS.flatMap { key -> (0 until 8).map { mix -> KeyChord(key, mix and 1 != 0, mix and 2 != 0, mix and 4 != 0) } }
            .associateBy { toolkit.ui.host.SystemChord(it.key, it.control, it.shift, it.alt) }
        held = system.held(asked.keys).mapKeys { (chord, _) -> asked.getValue(chord) }
    }

    /** Whether [chord] runs one of the program's commands. */
    fun runs(chord: KeyChord): Boolean = commands.any { chord in chords(it) }

    /** The command [event] runs, or null for one none does. */
    fun command(event: KeyEvent, on: Set<KeyScope> = KeyScope.ALL): C? = commands
        .filter { command -> chords(command).any { it.matches(event) } && scopesOf(command).any(on::contains) }
        .minByOrNull { command -> scopesOf(command).filter(on::contains).minOf { it.ordinal } }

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
        val previous = commands.firstOrNull { it.id != command.id && chord in chords(it) && scopesOf(it).any(scopesOf(command)::contains) }
        val next = chosen.toMutableMap()
        if (previous != null) next[previous.id] = chords(previous) - chord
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
        if (scheme == STANDARD) return
        scoped = emptyMap()
        keep(emptyMap())
    }

    /** Keeps [next] as the scheme's chords, those of the program's commands equal to their defaults left out. */
    private fun keep(next: Map<String, List<KeyChord>>) {
        fun isDefault(key: String, chords: List<KeyChord>) = byId[key]?.let { chords == defaultsOf(it) } ?: false
        if (scheme == STANDARD && next.all { (key, chords) -> isDefault(key, chords) }) return
        own()
        chosen = next.filterNot { (key, chords) -> isDefault(key, chords) }
        saveKeys()
    }

    companion object {
        /** The keys whose chords [learnHeld] asks the system about: those a command can be given. */
        private val ASKED_KEYS: List<Int> = (KeyEvent.VK_A..KeyEvent.VK_Z) + (KeyEvent.VK_0..KeyEvent.VK_9) + (KeyEvent.VK_F1..KeyEvent.VK_F12) + listOf(
            KeyEvent.VK_SPACE, KeyEvent.VK_TAB, KeyEvent.VK_ENTER, KeyEvent.VK_ESCAPE, KeyEvent.VK_BACK_SPACE, KeyEvent.VK_DELETE,
            KeyEvent.VK_INSERT, KeyEvent.VK_HOME, KeyEvent.VK_END, KeyEvent.VK_PAGE_UP, KeyEvent.VK_PAGE_DOWN, KeyEvent.VK_LEFT,
            KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_COMMA, KeyEvent.VK_PERIOD, KeyEvent.VK_SLASH,
            KeyEvent.VK_SEMICOLON, KeyEvent.VK_EQUALS, KeyEvent.VK_MINUS, KeyEvent.VK_OPEN_BRACKET, KeyEvent.VK_CLOSE_BRACKET,
            KeyEvent.VK_BACK_SLASH, KeyEvent.VK_BACK_QUOTE, KeyEvent.VK_QUOTE, KeyEvent.VK_PRINTSCREEN,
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
