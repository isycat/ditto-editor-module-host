package toolkit.appshell.keys

/**
 * A shipped scheme that binds the keys as another program does on this system, for a person used to it: chosen as
 * the program first starts ([Keymap.firstStart]) or later on the keys page, and never changed, as the standard scheme.
 * [chords] are by command id or action key ([KeyDeclaration.key]); an empty list leaves one without keys, and one not
 * named keeps its defaults.
 */
class KeyPreset(val name: String, val chords: Map<String, List<KeyChord>>) {
    init {
        require(name.isNotBlank() && name.none { it == '[' || it == ']' || it == '\n' }) { "a preset's name has no brackets or line breaks: $name" }
    }
}
