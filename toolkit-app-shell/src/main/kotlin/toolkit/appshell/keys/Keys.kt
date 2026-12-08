package toolkit.appshell.keys

import java.awt.event.KeyEvent
import toolkit.text.SourceText
import toolkit.text.loc

/** A key and the modifiers held with it, written as menus and the preferences write it: "Ctrl+Shift+S". */
data class KeyChord(val key: Int, val control: Boolean = false, val shift: Boolean = false, val alt: Boolean = false) {
    override fun toString(): String = text(mac = false)

    /** How the chord reads on a system: macOS names its Command and Option keys, which the same chord stands for. */
    fun text(mac: Boolean): String = buildString {
        if (control) append(if (mac) "Cmd+" else "Ctrl+")
        if (shift) append("Shift+")
        if (alt) append(if (mac) "Option+" else "Alt+")
        append(KEY_NAMES[key] ?: KeyEvent.getKeyText(key))
    }

    /** Whether [event] presses it: its key, with exactly its modifiers held, Cmd counting as Ctrl. */
    fun matches(event: KeyEvent): Boolean =
        event.keyCode == key && (event.isControlDown || event.isMetaDown) == control && event.isShiftDown == shift && event.isAltDown == alt

    companion object {
        /** The chord [event] presses, or null while only modifiers are down. */
        fun of(event: KeyEvent): KeyChord? = of(event.keyCode, event.isControlDown || event.isMetaDown, event.isShiftDown, event.isAltDown)

        /** The chord of [key] with these modifiers, or null when [key] is itself a modifier. */
        fun of(key: Int, control: Boolean, shift: Boolean, alt: Boolean): KeyChord? =
            if (key in MODIFIER_KEYS || key == KeyEvent.VK_UNDEFINED) null else KeyChord(key, control, shift, alt)

        /** The chord [text] writes as [toString] writes it, or null for none. */
        fun parse(text: String): KeyChord? {
            var rest = text.trim()
            var control = false
            var shift = false
            var alt = false
            while (true) {
                when {
                    rest.length > 5 && rest.startsWith("Ctrl+") -> control = true
                    rest.length > 6 && rest.startsWith("Shift+") -> shift = true
                    rest.length > 4 && rest.startsWith("Alt+") -> alt = true
                    else -> break
                }
                rest = rest.substringAfter('+')
            }
            return KEYS_BY_NAME[rest]?.let { KeyChord(it, control, shift, alt) }
        }

        private val MODIFIER_KEYS = setOf(KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT, KeyEvent.VK_ALT, KeyEvent.VK_META, KeyEvent.VK_ALT_GRAPH, KeyEvent.VK_WINDOWS)
    }
}

private fun ctrl(key: Int) = KeyChord(key, control = true)

/**
 * The keys a text field edits with, on every system (Cmd counts as Ctrl): select all, copy, cut, paste, undo and redo,
 * Windows' Insert forms of them, and deleting. While a field is being typed in they are the field's, whatever command
 * the keymap gives them.
 */
val TEXT_EDITING_CHORDS: Set<KeyChord> = setOf(
    ctrl(KeyEvent.VK_A), ctrl(KeyEvent.VK_C), ctrl(KeyEvent.VK_X), ctrl(KeyEvent.VK_V), ctrl(KeyEvent.VK_Z), ctrl(KeyEvent.VK_Y),
    KeyChord(KeyEvent.VK_Z, control = true, shift = true), ctrl(KeyEvent.VK_INSERT), KeyChord(KeyEvent.VK_INSERT, shift = true),
    KeyChord(KeyEvent.VK_DELETE, shift = true), KeyChord(KeyEvent.VK_DELETE), KeyChord(KeyEvent.VK_BACK_SPACE),
    ctrl(KeyEvent.VK_DELETE), ctrl(KeyEvent.VK_BACK_SPACE),
)
/**
 * Where a command's keys act: everywhere, or only while something is so, as in the program's main view, in a document's
 * tab, or with a tool chosen. In a scope the keys win over the same keys bound to another command everywhere, and two
 * commands conflict over keys only where their scopes meet. The entries go from the most particular to everywhere.
 */
enum class KeyScope {
    TOOL,
    DOCUMENT,

    /** In the program's main view, which the program names ([title]): the game editor's environment view. */
    VIEW,
    EVERYWHERE,
    ;

    /** What the keys page calls it, in a program whose main view is called [mainView] ("the environment view", translated). */
    fun title(mainView: String?): String = when (this) {
        TOOL -> "With a tool chosen".loc
        DOCUMENT -> "In a document's tab".loc
        VIEW -> "In {view}".loc("view" to checkNotNull(mainView) { "a program with no main view has no keys in one" })
        EVERYWHERE -> "Everywhere".loc
    }

    /** Where it acts, as a sentence goes on after "keys act" ("in the environment view"): [title] written to follow other words. */
    fun within(mainView: String?): String = when (this) {
        TOOL -> "with a tool chosen".loc
        DOCUMENT -> "in a document's tab".loc
        VIEW -> "in {view}".loc("view" to checkNotNull(mainView) { "a program with no main view has no keys in one" })
        EVERYWHERE -> "everywhere".loc
    }

    companion object {
        /** Scopes as the keymap file keeps them: their names, comma-separated. */
        fun written(scopes: Set<KeyScope>): String = entries.filter { it in scopes }.joinToString(",") { it.name }

        /** The scopes [text] names, or null where it names none. */
        fun read(text: String): Set<KeyScope>? =
            text.split(',').mapNotNull { name -> entries.firstOrNull { it.name == name.trim() } }.toSet().takeIf { it.isNotEmpty() }

        val ALL: Set<KeyScope> = entries.toSet()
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
 * The keys one part of a program declares, as the keys page lists them: under [title] (a module's name, "Code"), each
 * of their contexts under its own heading. English, translated where it is shown.
 */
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
    val icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    val formerly: String? = null,
) {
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
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    val enabled: () -> Boolean = { true },
    val fromWindow: Boolean = true,
    formerly: String? = null,
    val run: () -> Unit,
) : KeyDeclaration(id, title, explains, context, defaults, icon, formerly) {
    /** The key [declared], as its module declared it, run by [run] where [enabled] says it can. */
    constructor(declared: KeyDeclaration, enabled: () -> Boolean = { true }, fromWindow: Boolean = true, run: () -> Unit) :
        this(declared.id, declared.title, declared.explains, declared.context, declared.defaults, declared.icon, enabled, fromWindow, declared.formerly, run)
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
    for (letter in 'A'..'Z') put(KeyEvent.VK_A + (letter - 'A'), letter.toString())
    for (digit in 0..9) {
        put(KeyEvent.VK_0 + digit, digit.toString())
        put(KeyEvent.VK_NUMPAD0 + digit, "Num $digit")
    }
    for (number in 1..12) put(KeyEvent.VK_F1 + number - 1, "F$number")
    put(KeyEvent.VK_DELETE, "Delete")
    put(KeyEvent.VK_BACK_SPACE, "Backspace")
    put(KeyEvent.VK_INSERT, "Insert")
    put(KeyEvent.VK_HOME, "Home")
    put(KeyEvent.VK_END, "End")
    put(KeyEvent.VK_PAGE_UP, "Page Up")
    put(KeyEvent.VK_PAGE_DOWN, "Page Down")
    put(KeyEvent.VK_ENTER, "Enter")
    put(KeyEvent.VK_TAB, "Tab")
    put(KeyEvent.VK_SPACE, "Space")
    put(KeyEvent.VK_ESCAPE, "Escape")
    put(KeyEvent.VK_LEFT, "Left")
    put(KeyEvent.VK_RIGHT, "Right")
    put(KeyEvent.VK_UP, "Up")
    put(KeyEvent.VK_DOWN, "Down")
    put(KeyEvent.VK_COMMA, ",")
    put(KeyEvent.VK_PERIOD, ".")
    put(KeyEvent.VK_SLASH, "/")
    put(KeyEvent.VK_BACK_SLASH, "\\")
    put(KeyEvent.VK_SEMICOLON, ";")
    put(KeyEvent.VK_QUOTE, "'")
    put(KeyEvent.VK_BACK_QUOTE, "`")
    put(KeyEvent.VK_OPEN_BRACKET, "[")
    put(KeyEvent.VK_CLOSE_BRACKET, "]")
    put(KeyEvent.VK_MINUS, "-")
    put(KeyEvent.VK_EQUALS, "=")
    put(KeyEvent.VK_PLUS, "Plus")
    put(KeyEvent.VK_ADD, "Num +")
    put(KeyEvent.VK_SUBTRACT, "Num -")
    put(KeyEvent.VK_MULTIPLY, "Num *")
    put(KeyEvent.VK_DIVIDE, "Num /")
    put(KeyEvent.VK_DECIMAL, "Num .")
}

private val KEYS_BY_NAME: Map<String, Int> = KEY_NAMES.entries.associate { (key, name) -> name to key }
