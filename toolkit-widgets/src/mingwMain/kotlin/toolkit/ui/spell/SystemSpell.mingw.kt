@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.spell

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKStringFromUtf16
import kotlinx.cinterop.wcstr
import toolkit.ui.spell.windows.toolkit_spell_add
import toolkit.ui.spell.windows.toolkit_spell_free
import toolkit.ui.spell.windows.toolkit_spell_misspelled
import toolkit.ui.spell.windows.toolkit_spell_open
import toolkit.ui.spell.windows.toolkit_spell_suggest

/**
 * The Windows Spell Checking API (src/nativeInterop/cinterop/windowsSpell.def): the checker the system's own programs
 * use, in the person's language, whose user dictionary every program of theirs shares.
 */
private class WindowsChecker(private val checker: COpaquePointer) : SpellChecker {
    private val lock = SynchronizedObject()
    override val name = "Windows Spell Checking"

    override fun misspelled(word: String): Boolean = synchronized(lock) { memScoped { toolkit_spell_misspelled(checker, word.wcstr.ptr) != 0 } }

    override fun suggestions(word: String, limit: Int): List<String> = synchronized(lock) {
        memScoped {
            val found = allocArray<CPointerVar<UShortVar>>(limit)
            val count = toolkit_spell_suggest(checker, word.wcstr.ptr, found, limit)
            (0 until count).mapNotNull { index -> found[index]?.let { text -> text.toKStringFromUtf16().also { toolkit_spell_free(text) } } }
        }
    }

    override fun addToDictionary(word: String) {
        synchronized(lock) { memScoped { toolkit_spell_add(checker, word.wcstr.ptr) } }
    }
}

internal actual fun systemSpellChecker(): SpellChecker? = toolkit_spell_open()?.let(::WindowsChecker)
