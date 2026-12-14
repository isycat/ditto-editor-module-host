@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.spell

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.runBlocking
import platform.posix.getenv
import platform.posix.size_tVar
import toolkit.ui.spell.linux.toolkit_enchant_add
import toolkit.ui.spell.linux.toolkit_enchant_free
import toolkit.ui.spell.linux.toolkit_enchant_misspelled
import toolkit.ui.spell.linux.toolkit_enchant_open
import toolkit.ui.spell.linux.toolkit_enchant_suggest
import toolkit.ui.spell.linux.toolkit_hunspell_add
import toolkit.ui.spell.linux.toolkit_hunspell_free
import toolkit.ui.spell.linux.toolkit_hunspell_misspelled
import toolkit.ui.spell.linux.toolkit_hunspell_open
import toolkit.ui.spell.linux.toolkit_hunspell_suggest

/** The strings of a [count]-long C array of C strings, at most [limit]. */
private fun strings(array: CPointer<CPointerVar<ByteVar>>?, count: Int, limit: Int): List<String> =
    if (array == null) emptyList() else (0 until minOf(count, limit)).mapNotNull { array[it]?.toKString() }

/**
 * Enchant (src/nativeInterop/cinterop/linuxSpell.def), which reads and adds to Enchant's personal dictionary itself;
 * under KDE a word added goes to Sonnet's as well, and Sonnet's words ([personal]) are right too.
 */
private class EnchantChecker(private val dictionary: COpaquePointer, private val personal: DesktopDictionary) : SpellChecker {
    private val lock = SynchronizedObject()
    override val name = "Enchant"

    /** The desktop's own added words, read once: Enchant reads its own file, Sonnet's are read here. */
    private val desktop = HashSet(runBlocking { personal.words() })

    override fun misspelled(word: String): Boolean = synchronized(lock) { word !in desktop && toolkit_enchant_misspelled(dictionary, word) != 0 }

    override fun suggestions(word: String, limit: Int): List<String> = synchronized(lock) {
        memScoped {
            val count = alloc<size_tVar>()
            val list = toolkit_enchant_suggest(dictionary, word, count.ptr)
            strings(list, count.value.toInt(), limit).also { toolkit_enchant_free(dictionary, list) }
        }
    }

    override fun addToDictionary(word: String) {
        synchronized(lock) {
            toolkit_enchant_add(dictionary, word)
            // Under KDE, Sonnet's dictionary too, which its programs read.
            if (personal.kde) personal.add(word)
            desktop += word
        }
    }
}

/** Hunspell over a dictionary the system installs, with the desktop's own personal dictionaries: read at the start, a word added written to the desktop's. */
private class HunspellChecker(private val handle: COpaquePointer, private val personal: DesktopDictionary) : SpellChecker {
    private val lock = SynchronizedObject()
    override val name = "Hunspell"

    init {
        for (word in runBlocking { personal.words() }) toolkit_hunspell_add(handle, word)
    }

    override fun misspelled(word: String): Boolean = synchronized(lock) { toolkit_hunspell_misspelled(handle, word) != 0 }

    override fun suggestions(word: String, limit: Int): List<String> = synchronized(lock) {
        memScoped {
            val list = alloc<CPointerVar<CPointerVar<ByteVar>>>()
            val count = toolkit_hunspell_suggest(handle, word, list.ptr)
            strings(list.value, count, limit).also { toolkit_hunspell_free(handle, list.value, count) }
        }
    }

    override fun addToDictionary(word: String) {
        synchronized(lock) {
            toolkit_hunspell_add(handle, word)
            personal.add(word)
        }
    }
}

/** Enchant, else Hunspell with a dictionary the system installs, in the person's language; null where neither is there. */
internal actual fun systemSpellChecker(): SpellChecker? {
    val env = listOf("HOME", "XDG_CONFIG_HOME", "XDG_CURRENT_DESKTOP", "LC_ALL", "LC_MESSAGES", "LANG").mapNotNull { key -> getenv(key)?.toKString()?.let { key to it } }.toMap()
    val language = DesktopDictionary.languageOf(env)
    val personal = DesktopDictionary(env, language)
    toolkit_enchant_open(language)?.let { return EnchantChecker(it, personal) }
    val (aff, dic) = runBlocking { DesktopDictionary.hunspellDictionary(language, DesktopDictionary.HUNSPELL_DIRECTORIES) } ?: return null
    return toolkit_hunspell_open(aff.text, dic.text)?.let { HunspellChecker(it, personal) }
}
