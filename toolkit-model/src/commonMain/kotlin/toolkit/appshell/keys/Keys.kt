package toolkit.appshell.keys

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import toolkit.text.SourceText
import toolkit.text.loc
import toolkit.text.processStateOf

/**
 * Whether macOS's modifier keys read as the signs on them (⌃ ⌥ ⇧ ⌘, in that order, "⇧⌘S") rather than by name
 * ("Cmd+Shift+S") wherever a chord is written for a person ([KeyChord.text]). That is the look's to say: a frame that draws
 * the signs and has a font for them turns it on, and by name is how they read without one.
 */
object MacKeySigns {
    var shown: Boolean by processStateOf(false)
}

/**
 * A key and the modifiers held with it, written as menus and the preferences write it: "Ctrl+Shift+S". [control] is
 * Ctrl, and Cmd on macOS, as programs bind it there; [macControl] is macOS's own Control key, which IntelliJ IDEA and
 * VS Code bind apart from Cmd (^Space). [then] is a second key pressed after this one, as VS Code's Ctrl+K Ctrl+C: the
 * two together run what they are bound to, either alone nothing of theirs.
 */
@Stable
data class KeyChord(
    val key: Int,
    val control: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
    val macControl: Boolean = false,
    val then: KeyChord? = null,
) {
    init {
        require(then?.then == null) { "a chord is at most two keys" }
    }

    /** As the keymap files and preferences keep it, in English on every system and in every language: "Ctrl+Shift+S". */
    override fun toString(): String = written(mac = false, shown = false)

    /**
     * Whether it is a modifier key tapped twice, nothing else pressed, as IntelliJ's Double Shift ([doubleTap]), or
     * tapped twice and held while [then]'s key is pressed, as IntelliJ's Double Ctrl+Up adds a caret: the key is the one
     * tapped, [KeyCodes.CONTROL] the Ctrl key on every system, macOS's Control too, [KeyCodes.META] macOS's Cmd.
     */
    val doubleTap: Boolean get() {
        val second = then ?: return false
        return key in TAPPED_KEYS && !control && !shift && !alt && !macControl &&
            (second == KeyChord(key) || (second.key !in MODIFIER_KEYS && second == KeyChord(second.key)))
    }

    /**
     * Whether it is a modifier key alone, pressed and let go with nothing else ([alone]): "Alt", and a Mac's "Option". What
     * runs it hears the press and how it ended ([KeyHold]).
     */
    val loneModifier: Boolean get() = then == null && key in TAPPED_KEYS && !control && !shift && !alt && !macControl

    /** Its first key alone, as pressed before [then]. */
    val first: KeyChord get() = if (then == null) this else copy(then = null)

    /**
     * How the chord reads on a system: macOS names its Command and Option keys, which the same chord stands for, and
     * its Control key Ctrl; elsewhere macOS's Control writes as MacCtrl, as the shared keymap file keeps it.
     */
    /** How the chord reads on the system the program runs on ([text]). */
    fun text(): String = text(systemIsMac)

    /**
     * How the chord reads to a person on a system, its keys named in the language in use, as a keyboard of that language
     * labels them ("Strg+Leertaste" in German), and on macOS its modifiers as signs where the program shows them so
     * ([MacKeySigns]); [toString] is the form files keep.
     */
    fun text(mac: Boolean): String = if (mac && MacKeySigns.shown) signed() else named(mac)

    /** [text] with every key by its name, signs shown or not: what a person may type to find it. */
    fun named(mac: Boolean): String = written(mac, shown = true)

    private fun signed(): String = buildString {
        val name = KEY_NAMES[key]?.let { keyLabel(it, mac = true) } ?: keyName(key)
        if (doubleTap) {
            append(keyLabel("Double", mac = true)).append(' ').append(tapSign(key))
            then!!.key.takeIf { it != key }?.let { append(KeyChord(it).signed()) }
            return@buildString
        }
        if (loneModifier) return tapSign(key)
        if (macControl) append('⌃')
        if (alt) append('⌥')
        if (shift) append('⇧')
        if (control) append('⌘')
        append(name)
        if (then != null) append(' ').append(then.signed())
    }

    private fun written(mac: Boolean, shown: Boolean): String = buildString {
        fun name(english: String) = if (shown) keyLabel(english, mac) else english
        fun keyOf(code: Int) = KEY_NAMES[code]?.let(::name) ?: keyName(code)
        if (doubleTap) return name("Double") + " " + name(tapName(key, mac)) + then!!.key.takeIf { it != key }?.let { "+" + keyOf(it) }.orEmpty()
        if (loneModifier) return name(tapName(key, mac))
        if (macControl) append(name(if (mac) "Ctrl" else "MacCtrl")).append('+')
        if (control) append(name(if (mac) "Cmd" else "Ctrl")).append('+')
        if (shift) append(name("Shift")).append('+')
        if (alt) append(name(if (mac) "Option" else "Alt")).append('+')
        append(keyOf(key))
        if (then != null) append(' ').append(then.written(mac, shown))
    }

    companion object {
        /** The chord of [key] with these modifiers, or null when [key] is itself a modifier. */
        fun of(key: Int, control: Boolean, shift: Boolean, alt: Boolean, macControl: Boolean = false): KeyChord? =
            if (key in MODIFIER_KEYS || key == KeyCodes.UNDEFINED) null else KeyChord(key, control, shift, alt, macControl)

        /**
         * The chord a key event presses on this system, from the modifiers it says are down: on macOS Cmd is [control]
         * and Control is [macControl]; elsewhere Ctrl, or the system key, is [control].
         */
        fun pressed(key: Int, ctrlDown: Boolean, metaDown: Boolean, shift: Boolean, alt: Boolean): KeyChord? =
            if (systemIsMac) of(key, metaDown, shift, alt, macControl = ctrlDown) else of(key, ctrlDown || metaDown, shift, alt)

        /**
         * [key], one of Shift, Ctrl, Alt and Meta (macOS's Cmd), tapped twice ([doubleTap]); with [held], tapped twice
         * and held while [held] is pressed.
         */
        fun doubleTap(key: Int, held: Int? = null): KeyChord {
            require(key in TAPPED_KEYS) { "only Shift, Ctrl, Alt and Meta are tapped twice: $key" }
            require(held == null || held !in MODIFIER_KEYS) { "a key pressed after a double tap is no modifier: $held" }
            return KeyChord(key, then = KeyChord(held ?: key))
        }

        /**
         * [key], one of Shift, Ctrl, Alt and Meta, by itself ([loneModifier]): the key named, as for [doubleTap], so
         * [KeyCodes.CONTROL] is the Ctrl key on macOS too, and [KeyCodes.META] its Cmd.
         */
        fun alone(key: Int): KeyChord {
            require(key in TAPPED_KEYS) { "only Shift, Ctrl, Alt and Meta are pressed alone: $key" }
            return KeyChord(key)
        }

        /** The chord [text] writes as [toString] writes it, or null for none. */
        fun parse(text: String): KeyChord? {
            val trimmed = text.trim()
            if (trimmed.startsWith("Double ")) {
                val rest = trimmed.removePrefix("Double ").trim()
                val tapped = TAPPED_KEYS.firstOrNull { rest == tapName(it, mac = false) || rest.startsWith(tapName(it, mac = false) + "+") } ?: return null
                val held = rest.removePrefix(tapName(tapped, mac = false)).removePrefix("+").takeIf { it.isNotEmpty() }?.let { KEYS_BY_NAME[it] ?: return null }
                return if (held != null && held in MODIFIER_KEYS) null else doubleTap(tapped, held)
            }
            TAPPED_KEYS.firstOrNull { trimmed == tapName(it, mac = false) }?.let { return alone(it) }
            stroke(trimmed)?.let { return it }
            // Two keys, one after the other: split at the space between them (a key's own name may hold one, "Page Up").
            for ((at, c) in trimmed.withIndex()) {
                if (c != ' ') continue
                val first = stroke(trimmed.substring(0, at)) ?: continue
                val second = stroke(trimmed.substring(at + 1)) ?: continue
                return first.copy(then = second)
            }
            return null
        }

        private fun stroke(text: String): KeyChord? {
            var rest = text.trim()
            var control = false
            var shift = false
            var alt = false
            var macControl = false
            while (true) {
                when {
                    rest.length > 8 && rest.startsWith("MacCtrl+") -> macControl = true
                    rest.length > 5 && rest.startsWith("Ctrl+") -> control = true
                    rest.length > 6 && rest.startsWith("Shift+") -> shift = true
                    rest.length > 4 && rest.startsWith("Alt+") -> alt = true
                    else -> break
                }
                rest = rest.substringAfter('+')
            }
            return KEYS_BY_NAME[rest]?.let { KeyChord(it, control, shift, alt, macControl) }
        }

        internal val TAPPED_KEYS = setOf(KeyCodes.SHIFT, KeyCodes.CONTROL, KeyCodes.ALT, KeyCodes.META)

        private fun tapName(key: Int, mac: Boolean): String = when (key) {
            KeyCodes.SHIFT -> "Shift"
            KeyCodes.CONTROL -> "Ctrl"
            KeyCodes.ALT -> if (mac) "Option" else "Alt"
            else -> if (mac) "Cmd" else "Meta"
        }

        private fun tapSign(key: Int): String = when (key) {
            KeyCodes.SHIFT -> "⇧"
            KeyCodes.CONTROL -> "⌃"
            KeyCodes.ALT -> "⌥"
            else -> "⌘"
        }

        private val MODIFIER_KEYS = setOf(KeyCodes.CONTROL, KeyCodes.SHIFT, KeyCodes.ALT, KeyCodes.META, KeyCodes.ALT_GRAPH, KeyCodes.WINDOWS)
    }
}

/**
 * A key's English name as a keyboard of the language in use labels it, on a Mac where [mac]: "Ctrl" as "Strg", "Space"
 * as "Leertaste" in German. A name of one letter or digit, or a symbol, is the same everywhere.
 */
internal fun keyLabel(english: String, mac: Boolean): String = when (english) {
    "Double" -> "Double".loc(context = "a modifier key tapped twice")
    // macOS's Control key, labelled so on every Mac keyboard; elsewhere the Control key as its keyboards label it (Strg).
    "Ctrl" -> if (mac) "Ctrl".loc(context = "the Mac key") else "Ctrl".loc(context = "a key")
    "MacCtrl" -> "MacCtrl".loc(context = "a key")
    "Cmd" -> "Cmd".loc(context = "a key")
    "Shift" -> "Shift".loc(context = "a key")
    "Alt" -> "Alt".loc(context = "a key")
    "Option" -> "Option".loc(context = "a key")
    "Meta" -> "Meta".loc(context = "a key")
    // Beside a menu's entries and on key caps, as the design writes them. A Mac's Delete is another key on most keyboards.
    "Delete" -> if (mac) "Delete".loc(context = "a key") else "Del".loc(context = "a key")
    "Backspace" -> "Backspace".loc(context = "a key")
    "Insert" -> "Insert".loc(context = "a key")
    "Home" -> "Home".loc(context = "a key")
    "End" -> "End".loc(context = "a key")
    "Page Up" -> "Page Up".loc(context = "a key")
    "Page Down" -> "Page Down".loc(context = "a key")
    "Enter" -> "Enter".loc(context = "a key")
    "Tab" -> "Tab".loc(context = "a key")
    "Space" -> "Space".loc(context = "a key")
    "Escape" -> "Esc".loc(context = "a key")
    "Left" -> "Left".loc(context = "a key")
    "Right" -> "Right".loc(context = "a key")
    "Up" -> "Up".loc(context = "a key")
    "Down" -> "Down".loc(context = "a key")
    "Plus" -> "Plus".loc(context = "a key")
    else -> english
}

/** The name a platform gives [key] where [KEY_NAMES] has none. */
internal expect fun keyName(key: Int): String

/** Whether the program runs on macOS, where Cmd and Option stand for Ctrl and Alt. */
internal expect val systemIsMac: Boolean

private fun ctrl(key: Int) = KeyChord(key, control = true)

/**
 * The keys a text field edits with, on every system (Cmd counts as Ctrl): select all, copy, cut, paste, undo and redo,
 * Windows' Insert forms of them, and deleting. While a field is being typed in they are the field's, whatever command
 * the keymap gives them.
 */
val TEXT_EDITING_CHORDS: Set<KeyChord> = setOf(
    ctrl(KeyCodes.A), ctrl(KeyCodes.C), ctrl(KeyCodes.X), ctrl(KeyCodes.V), ctrl(KeyCodes.Z), ctrl(KeyCodes.Y),
    KeyChord(KeyCodes.Z, control = true, shift = true), ctrl(KeyCodes.INSERT), KeyChord(KeyCodes.INSERT, shift = true),
    KeyChord(KeyCodes.DELETE, shift = true), KeyChord(KeyCodes.DELETE), KeyChord(KeyCodes.BACK_SPACE),
    ctrl(KeyCodes.DELETE), ctrl(KeyCodes.BACK_SPACE),
)

/**
 * Whether the chord types a character into a text field: a letter, a digit, a space or a punctuation key, alone or with
 * Shift. While a field is being typed in it is the field's, as [TEXT_EDITING_CHORDS] are, whatever command the keymap
 * gives it: a space typed into a search field never also runs the command Space runs.
 */
val KeyChord.typesText: Boolean
    get() = then == null && !control && !alt && !macControl && key in TEXT_KEYS

private val TEXT_KEYS: Set<Int> = buildSet {
    addAll(KeyCodes.A..KeyCodes.Z)
    addAll(KeyCodes.DIGIT_0..KeyCodes.DIGIT_9)
    addAll(KeyCodes.NUMPAD_0..KeyCodes.NUMPAD_9)
    addAll(
        listOf(
            KeyCodes.SPACE, KeyCodes.COMMA, KeyCodes.MINUS, KeyCodes.PERIOD, KeyCodes.SLASH, KeyCodes.SEMICOLON, KeyCodes.EQUALS,
            KeyCodes.OPEN_BRACKET, KeyCodes.BACK_SLASH, KeyCodes.CLOSE_BRACKET, KeyCodes.BACK_QUOTE, KeyCodes.QUOTE,
            KeyCodes.MULTIPLY, KeyCodes.ADD, KeyCodes.SUBTRACT, KeyCodes.DECIMAL, KeyCodes.DIVIDE,
        ),
    )
}
/**
 * Where keys act: everywhere, or only while something is so, as in the program's main view, in a document's tab, or
 * with a tool chosen. In a scope the keys win over the same keys bound everywhere, and two commands conflict over keys
 * only where their scopes meet. The host's own are [TOOL], [DOCUMENT], [VIEW] and [EVERYWHERE]; a module declares its
 * own for its keys ([KeyDeclaration.scopes]) with what tells when each is on
 * (com.isycat.editormodule.extension.EditorExtensionHost.keyScope): in a sketch, with something movable picked. [id]
 * names it in the keymap file; [named] is what the keys page calls it and [following] how a sentence says it after
 * "keys act" ("in a sketch"), English that they translate as they show it. One with an icon where its keys' scopes are
 * toggled is a toolkit.appshell.keys.ShownKeyScope.
 */
@Stable
open class KeyScope(
    val id: String,
    private val named: SourceText,
    private val following: SourceText,
) {
    init {
        require(id.isNotEmpty() && id.none { it == '/' || it == '=' || it == ',' || it.isWhitespace() }) { "a key scope's id is one word: \"$id\"" }
    }

    /** What the keys page calls it, in a program whose main view is called [mainView] ("the environment view", translated). */
    fun title(mainView: String?): String = when (this) {
        VIEW -> "In {view}".loc("view" to checkNotNull(mainView) { "a program with no main view has no keys in one" })
        else -> named.loc
    }

    /** Where it acts, as a sentence goes on after "keys act" ("in the environment view"): [title] written to follow other words. */
    fun within(mainView: String?): String = when (this) {
        VIEW -> "in {view}".loc("view" to checkNotNull(mainView) { "a program with no main view has no keys in one" })
        else -> following.loc
    }

    override fun equals(other: Any?) = other is KeyScope && other.id == id

    override fun hashCode() = id.hashCode()

    override fun toString() = id

    companion object {
        val TOOL = KeyScope("TOOL", "With a tool chosen", "with a tool chosen")
        val DOCUMENT = KeyScope("DOCUMENT", "In a document's tab", "in a document's tab")

        /** In the program's main view, which the program names ([title]): the game editor's environment view. */
        val VIEW = KeyScope("VIEW", "In {view}", "in {view}")
        val EVERYWHERE = KeyScope("EVERYWHERE", "Everywhere", "everywhere")

        /** The host's own scopes, from the most particular to everywhere. */
        val entries: List<KeyScope> = listOf(TOOL, DOCUMENT, VIEW, EVERYWHERE)

        val ALL: Set<KeyScope> = entries.toSet()

        /** Scopes as the keymap file keeps them: their ids, comma-separated, in the order of [order]. */
        fun written(scopes: Set<KeyScope>, order: List<KeyScope> = entries): String =
            (order.filter { it in scopes } + scopes.filter { it !in order }).joinToString(",") { it.id }

        /**
         * The scopes [text] names, or null where it names none: the host's own as they are, a module's by its id alone,
         * which is all a scope is known by in the file and all it is compared by.
         */
        fun read(text: String): Set<KeyScope>? = text.split(',').map { it.trim() }.filter { it.isNotEmpty() && it.none { c -> c == '/' || c == '=' || c.isWhitespace() } }
            .map { id -> entries.firstOrNull { it.id == id } ?: KeyScope(id, id, id) }.toSet().takeIf { it.isNotEmpty() }
    }
}

/**
 * A part of the editor with keys of its own, heard only while it is in front or chosen: a kind of tab (the plant
 * editor), a tool on the environment view's strip (the clip tool). The same chord can do one thing in one and another
 * in another, and in each it goes before the editor's own commands, which are heard everywhere. [id] names it in the
 * keymap file; [title] is how the shortcuts window and quick search name it, English that they translate as they show it.
 */
class KeyContext(val id: String, val title: SourceText) {
    init {
        require(id.isNotEmpty() && id.none { it == '/' || it == '=' || it == ',' || it.isWhitespace() }) { "a key context's id is one word: \"$id\"" }
    }

    override fun equals(other: Any?) = other is KeyContext && other.id == id

    override fun hashCode() = id.hashCode()

    override fun toString() = id
}

/**
 * The keys one part of a program declares, as the keys page lists them: under the heading each gives
 * ([KeyDeclaration.heading]), those without one under [title] (a module's name, "Code"), each of their contexts under its own. English, translated where it is shown.
 */
@Stable
class KeySection(val title: SourceText, val keys: List<KeyDeclaration>) {
    companion object {
        /** [keys] in a section for each of their contexts, named as the context is: keys no module declared, a program's own. */
        fun byContext(keys: Collection<KeyDeclaration>): List<KeySection> =
            keys.groupBy { it.context }.map { (context, declared) -> KeySection(context.title, declared) }
    }
}

/**
 * A key of a [context]'s own that a module declares as it installs ([com.isycat.editormodule.extension.EditorExtensionHost.keys], or a program declares):
 * [title], as quick search and the keys page name it, what it [explains] (English, which they translate as they show it), and its [defaults] keys, which the person can
 * change on the keys page whether or not anything of the module is open. [id] names it within its context in the keymap
 * file. Where the module's tab or tool is in front, a [KeyAction] made from it runs it. [formerly] is the editor command
 * id it was kept under before a module had it: chords the person chose for that command run it until they change it.
 */
open class KeyDeclaration(
    val id: String,
    val title: SourceText,
    val explains: SourceText,
    val context: KeyContext,
    val defaults: List<KeyChord>,
    val formerly: String? = null,
    /**
     * Where its keys may act within its context, most particular first, the person choosing among them on the keys page
     * (each a toggle), its keys acting in the first until they do: none for keys that act wherever its context is in
     * front, as most do.
     */
    val scopes: List<KeyScope> = emptyList(),
    /**
     * The heading it stands under on the keys page, as a command's ([KeyCommand.heading]): "Sketch". English, translated
     * where it is shown. Without one it stands under its module's name.
     */
    val heading: SourceText = "",
) {
    // Without heading, as modules built against 0.58.0 and older call it.
    @Deprecated("Kept for modules built against 0.58.0", level = DeprecationLevel.HIDDEN)
    constructor(
        id: String, title: SourceText, explains: SourceText, context: KeyContext, defaults: List<KeyChord>, formerly: String? = null, scopes: List<KeyScope> = emptyList(),
    ) : this(id, title, explains, context, defaults, formerly, scopes, "")

    init {
        require(id.isNotEmpty() && id.none { it == '/' || it == '=' || it == ',' || it.isWhitespace() }) { "a key's id is one word: \"$id\"" }
    }

    /** Its name in the keymap file: its context's id, then its own, "clip/keep-other". */
    val key: String get() = "${context.id}/$id"
}

/**
 * A key of a [context]'s own as its tab or tool runs it: run by [run] where [enabled] says it can, from its [defaults]
 * keys unless the person chose others. Its keys are heard only while its context is in front, before the editor's
 * commands, so they may be keys the editor or another context uses for something else. Where [fromWindow] is false its
 * keys are heard only from the text it acts on, while that has the keyboard (a code editor's Backspace), never from the
 * window, where a field or a preview let the key through.
 */
class KeyAction(
    id: String,
    title: SourceText,
    explains: SourceText,
    context: KeyContext,
    defaults: List<KeyChord>,
    val enabled: () -> Boolean = { true },
    val fromWindow: Boolean = true,
    formerly: String? = null,
    scopes: List<KeyScope> = emptyList(),
    /**
     * What it does as a modifier key it is bound to alone ("Alt") goes down and ends, in place of [run], which any other
     * key runs; where null, [run] runs as that key is let go with nothing else pressed meanwhile.
     */
    val hold: KeyHold? = null,
    val run: () -> Unit,
) : KeyDeclaration(id, title, explains, context, defaults, formerly, scopes) {
    /** The key [declared], as its module declared it, run by [run] where [enabled] says it can. */
    constructor(declared: KeyDeclaration, enabled: () -> Boolean = { true }, fromWindow: Boolean = true, hold: KeyHold? = null, run: () -> Unit) :
        this(declared.id, declared.title, declared.explains, declared.context, declared.defaults, enabled, fromWindow, declared.formerly, declared.scopes, hold, run)

    // Without hold, as modules built against 0.44.0 and older call them.
    @Deprecated("Kept for modules built against 0.44.0", level = DeprecationLevel.HIDDEN)
    constructor(
        id: String, title: SourceText, explains: SourceText, context: KeyContext, defaults: List<KeyChord>, enabled: () -> Boolean = { true },
        fromWindow: Boolean = true, formerly: String? = null, scopes: List<KeyScope> = emptyList(), run: () -> Unit,
    ) : this(id, title, explains, context, defaults, enabled, fromWindow, formerly, scopes, null, run)

    @Deprecated("Kept for modules built against 0.44.0", level = DeprecationLevel.HIDDEN)
    constructor(declared: KeyDeclaration, enabled: () -> Boolean = { true }, fromWindow: Boolean = true, run: () -> Unit) :
        this(declared, enabled, fromWindow, null, run)
}

/**
 * A command of a program's own, heard wherever its keys act ([KeyScope]), not only while a tab or tool is in front: its
 * [id] in the keymap file ("save-as"), its [title], the one name menus, quick search and the keys page call it by, what
 * it [explains], the [heading] it stands under on the keys page (each English, translated where it is shown), its [defaults] keys, and those it has on macOS where
 * they differ ([macDefaults]). Programs that share a command (Close tab) share its [id], so one binding holds in each.
 */
interface KeyCommand {
    val id: String
    val title: SourceText
    val explains: SourceText
    val heading: SourceText
    val defaults: List<KeyChord>
    val macDefaults: List<KeyChord>? get() = null
}

/** A program's command, as [KeyCommand] says each part. */
class ProgramCommand(
    override val id: String,
    override val title: SourceText,
    override val explains: SourceText,
    override val heading: SourceText,
    override val defaults: List<KeyChord>,
    override val macDefaults: List<KeyChord>? = null,
) : KeyCommand {
    init {
        require(id.isNotEmpty() && id.none { it == '/' || it == '=' || it == ',' || it.isWhitespace() }) { "a command's id is one word: \"$id\"" }
    }
}

/** How chords write their keys, where Java's own names would differ by locale or read poorly. */
private val KEY_NAMES: Map<Int, String> = buildMap {
    for (letter in 'A'..'Z') put(KeyCodes.A + (letter - 'A'), letter.toString())
    for (digit in 0..9) {
        put(KeyCodes.DIGIT_0 + digit, digit.toString())
        put(KeyCodes.NUMPAD_0 + digit, "Num $digit")
    }
    for (number in 1..12) put(KeyCodes.F1 + number - 1, "F$number")
    put(KeyCodes.DELETE, "Delete")
    put(KeyCodes.BACK_SPACE, "Backspace")
    put(KeyCodes.INSERT, "Insert")
    put(KeyCodes.HOME, "Home")
    put(KeyCodes.END, "End")
    put(KeyCodes.PAGE_UP, "Page Up")
    put(KeyCodes.PAGE_DOWN, "Page Down")
    put(KeyCodes.ENTER, "Enter")
    put(KeyCodes.TAB, "Tab")
    put(KeyCodes.SPACE, "Space")
    put(KeyCodes.ESCAPE, "Escape")
    put(KeyCodes.LEFT, "Left")
    put(KeyCodes.RIGHT, "Right")
    put(KeyCodes.UP, "Up")
    put(KeyCodes.DOWN, "Down")
    put(KeyCodes.COMMA, ",")
    put(KeyCodes.PERIOD, ".")
    put(KeyCodes.SLASH, "/")
    put(KeyCodes.BACK_SLASH, "\\")
    put(KeyCodes.SEMICOLON, ";")
    put(KeyCodes.QUOTE, "'")
    put(KeyCodes.BACK_QUOTE, "`")
    put(KeyCodes.OPEN_BRACKET, "[")
    put(KeyCodes.CLOSE_BRACKET, "]")
    put(KeyCodes.MINUS, "-")
    put(KeyCodes.EQUALS, "=")
    put(KeyCodes.PLUS, "Plus")
    put(KeyCodes.ADD, "Num +")
    put(KeyCodes.SUBTRACT, "Num -")
    put(KeyCodes.MULTIPLY, "Num *")
    put(KeyCodes.DIVIDE, "Num /")
    put(KeyCodes.DECIMAL, "Num .")
}

private val KEYS_BY_NAME: Map<String, Int> = KEY_NAMES.entries.associate { (key, name) -> name to key }
