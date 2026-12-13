package toolkit.files

/**
 * What an application remembers for the person using it, across projects: small texts by key. On the desktop each is a
 * file in the person's own directory, written atomically; in a browser, the origin's storage.
 */
expect open class Preferences {
    /** The value kept under [key], or null for none. */
    fun read(key: String): String?

    /** Keeps [value] under [key]. */
    fun write(key: String, value: String)

    companion object {
        /**
         * The preferences the editor and the tools made of its parts share (the code editors' among them), so a choice
         * made in one holds in the others.
         */
        fun shared(): Preferences

        /**
         * What the product's program [program] (its id, as dittoCODE's `ide`) keeps of its own: the directories and files
         * opened lately, its window. The one definition every platform's program reads, so its runs agree.
         */
        fun ofProgram(program: String): Preferences
    }
}

/** Whether [key] can name a preference: letters, digits, `-`, `_` and `.`. */
internal fun preferenceKey(key: String): String {
    require(key.isNotEmpty() && key.all { it.isLetterOrDigit() || it in "-_." }) { "not a preference key: $key" }
    return key
}
