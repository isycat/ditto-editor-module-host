package toolkit.ui.spell

import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore
import toolkit.files.systemFiles

/**
 * The words the person added on their Linux desktop, in the files its spell checking keeps them in: Enchant's
 * (`$XDG_CONFIG_HOME/enchant/<language>.dic`, GNOME's and GTK's programs), KDE's Sonnet's (`~/.hunspell_<language>`,
 * and its ignore list `ignore_<language>` in `$XDG_CONFIG_HOME/KDE/Sonnet.conf`). Every one is read, so a word added
 * in any program of theirs is right here; a word added here goes to the one the desktop in use reads: Sonnet's under KDE
 * (`XDG_CURRENT_DESKTOP`), Enchant's elsewhere.
 */
class DesktopDictionary(env: Map<String, String>, private val language: String, private val files: FileStore = systemFiles) {
    private val home: String = env["HOME"].orEmpty()
    private val config: String = env["XDG_CONFIG_HOME"]?.takeIf { it.isNotBlank() } ?: "$home/.config"

    /** Enchant's personal dictionary for the language. */
    val enchant: FilePath = FilePath.of("$config/enchant/$language.dic")

    /** KDE Sonnet's personal dictionary for the language (its Hunspell plugin's). */
    val sonnet: FilePath = FilePath.of("$home/.hunspell_$language")

    private val sonnetSettings: FilePath = FilePath.of("$config/KDE/Sonnet.conf")

    /** Whether the desktop in use is KDE's, whose programs check through Sonnet. */
    val kde: Boolean = env["XDG_CURRENT_DESKTOP"].orEmpty().split(':').any { it.equals("KDE", ignoreCase = true) }

    /** The file a word added here is written to. */
    val added: FilePath get() = if (kde) sonnet else enchant

    /** Every word the person added or told Sonnet to ignore, in every file. */
    suspend fun words(): Set<String> {
        val words = HashSet<String>()
        for (file in listOf(enchant, sonnet)) for (line in lines(file)) {
            // Sonnet's file: `word/affixes` adds with affixes, `*word` takes a word away.
            if (line.isBlank() || line.startsWith('*')) continue
            words += line.substringBefore('/').trim()
        }
        val key = "ignore_$language="
        for (line in lines(sonnetSettings)) if (line.startsWith(key)) words += line.removePrefix(key).split(',').map { it.trim().removeSurrounding("\"") }.filter(String::isNotEmpty)
        return words
    }

    /** Adds [word] to [added]. */
    fun add(word: String) {
        try {
            files.appending(added).run {
                append(word + "\n")
                close()
            }
        } catch (_: FileProblem) {
            // Not writable: the word is right for this run alone.
        }
    }

    private suspend fun lines(file: FilePath): List<String> = try {
        files.read(file).decodeToString().lines().let { if (it.lastOrNull() == "") it.dropLast(1) else it }
    } catch (_: FileProblem) {
        emptyList()
    }

    companion object {
        /** The language tag the person's locale names, as `en_GB` from `en_GB.UTF-8`; `en_US` where it names none. */
        fun languageOf(env: Map<String, String>): String {
            for (key in listOf("LC_ALL", "LC_MESSAGES", "LANG")) {
                val value = env[key]?.substringBefore('.')?.substringBefore('@')?.trim().orEmpty()
                if (value.isNotEmpty() && value != "C" && value != "POSIX") return value
            }
            return "en_US"
        }

        /** The directories a Linux system installs Hunspell's dictionaries in. */
        val HUNSPELL_DIRECTORIES: List<FilePath> = listOf("/usr/share/hunspell", "/usr/share/myspell", "/usr/share/myspell/dicts", "/usr/share/hunspell-dicts").map(FilePath::of)

        /** The Hunspell dictionary (`.aff`, `.dic`) for [language], its region upper case, or en_US, in [directories]; null where none is there. */
        suspend fun hunspellDictionary(language: String, directories: List<FilePath>, files: FileStore = systemFiles): Pair<FilePath, FilePath>? {
            val names = listOf(language, language.substringBefore('_') + "_" + language.substringAfter('_', "").uppercase(), "en_US").distinct()
            for (name in names) for (directory in directories) {
                val aff = directory.resolve("$name.aff")
                val dic = directory.resolve("$name.dic")
                if (files.kind(aff) == toolkit.files.FileKind.FILE && files.kind(dic) == toolkit.files.FileKind.FILE) return aff to dic
            }
            return null
        }
    }
}
