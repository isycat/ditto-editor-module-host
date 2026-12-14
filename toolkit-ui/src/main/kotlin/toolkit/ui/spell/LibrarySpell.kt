package toolkit.ui.spell

import org.lwjgl.system.APIUtil
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.SharedLibrary
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.LONG
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.ULONG
import toolkit.lwjgl.NativeFunction.Type.VOID
import java.nio.file.Files
import java.nio.file.Path

/**
 * The spell checkers a desktop's libraries give, loaded by their sonames where a system has them: Enchant, else Hunspell
 * with the dictionaries a system installs; either with the desktop's own personal dictionaries ([DesktopDictionary]).
 * A system with neither (every Windows and macOS one, which have their own checkers) has no checker from here, and says none.
 */
object LibrarySpell {
    /** The checker a system's libraries give, or null where there is none. */
    fun find(env: Map<String, String> = System.getenv()): SpellChecker? {
        val language = languageOf(env)
        val personal = DesktopDictionary(env, language)
        return runCatching { EnchantChecker.open(language, personal) }.getOrNull()
            ?: runCatching { HunspellChecker.open(language, DesktopDictionary.HUNSPELL_DIRECTORIES.map { Path.of(it.text) }, personal) }.getOrNull()
    }

    /** The language tag the person's locale names, as `en_GB` from `en_GB.UTF-8`; `en_US` where it names none. */
    fun languageOf(env: Map<String, String>): String = DesktopDictionary.languageOf(env)

    internal fun library(vararg names: String): SharedLibrary? {
        LwjglSetup.ensure()
        for (name in names) runCatching { APIUtil.apiCreateLibrary(name) }.getOrNull()?.let { return it }
        return null
    }

    internal fun function(library: SharedLibrary, name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type): NativeFunction =
        NativeFunction(library.getFunctionAddress(name).also { check(it != MemoryUtil.NULL) { "no $name" } }, returns, *arguments)

    /** Strings of a NULL-ended or [count]-long C array of C strings. */
    internal fun strings(array: Long, count: Int, limit: Int): List<String> =
        if (array == MemoryUtil.NULL) emptyList() else (0 until minOf(count, limit)).mapNotNull { MemoryUtil.memGetAddress(array + it * 8L).takeIf { s -> s != MemoryUtil.NULL }?.let(MemoryUtil::memUTF8) }
}

/**
 * Enchant (`libenchant-2`), which reads and adds to Enchant's personal dictionary itself; under KDE a word added goes
 * to Sonnet's as well, and Sonnet's words ([personal]) are right too.
 */
internal class EnchantChecker private constructor(library: SharedLibrary, private val dictionary: Long, private val personal: DesktopDictionary?) : SpellChecker {
    override val name = "Enchant"
    private val check = LibrarySpell.function(library, "enchant_dict_check", INT, POINTER, POINTER, LONG)
    private val suggest = LibrarySpell.function(library, "enchant_dict_suggest", POINTER, POINTER, POINTER, LONG, POINTER)
    private val free = LibrarySpell.function(library, "enchant_dict_free_string_list", VOID, POINTER, POINTER)
    private val add = LibrarySpell.function(library, "enchant_dict_add", VOID, POINTER, POINTER, LONG)

    @Synchronized
    override fun misspelled(word: String): Boolean = word !in desktop && MemoryStack.stackPush().use { stack ->
        check.call(dictionary, MemoryUtil.memAddress(stack.UTF8(word)), -1L).toInt() > 0
    }

    /** The desktop's own added words, read once: Enchant reads its own file, Sonnet's are read here. */
    private val desktop: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply { personal?.let { addAll(kotlinx.coroutines.runBlocking { it.words() }) } }

    @Synchronized
    override fun suggestions(word: String, limit: Int): List<String> = MemoryStack.stackPush().use { stack ->
        val count = stack.mallocLong(1)
        val list = suggest.call(dictionary, MemoryUtil.memAddress(stack.UTF8(word)), -1L, MemoryUtil.memAddress(count))
        val found = LibrarySpell.strings(list, count.get(0).toInt(), limit)
        if (list != MemoryUtil.NULL) free.call(dictionary, list)
        found
    }

    @Synchronized
    override fun addToDictionary(word: String) {
        MemoryStack.stackPush().use { stack -> add.call(dictionary, MemoryUtil.memAddress(stack.UTF8(word)), -1L) }
        // Under KDE, Sonnet's dictionary too, which its programs read.
        if (personal?.kde == true) personal.add(word)
        desktop += word
    }

    companion object {
        /** The checker for [language], or null where Enchant is not installed or has no dictionary for it. */
        fun open(language: String, personal: DesktopDictionary? = null): EnchantChecker? {
            val library = LibrarySpell.library("libenchant-2.so.2", "libenchant.so.1") ?: return null
            val init = LibrarySpell.function(library, "enchant_broker_init", POINTER)
            val request = LibrarySpell.function(library, "enchant_broker_request_dict", POINTER, POINTER, POINTER)
            val broker = init.call()
            if (broker == MemoryUtil.NULL) return null
            val dictionary = MemoryStack.stackPush().use { stack -> request.call(broker, MemoryUtil.memAddress(stack.UTF8(language))) }
            return if (dictionary == MemoryUtil.NULL) null else EnchantChecker(library, dictionary, personal)
        }
    }
}

/**
 * Hunspell (`libhunspell`) over a dictionary a system installs (`<language>.aff` and `.dic`), with the desktop's own
 * personal dictionaries ([personal]): every one read at the start, a word added written to the desktop's.
 */
internal class HunspellChecker private constructor(library: SharedLibrary, private val handle: Long, private val personal: DesktopDictionary?) : SpellChecker {
    override val name = "Hunspell"
    private val spell = LibrarySpell.function(library, "Hunspell_spell", INT, POINTER, POINTER)
    private val suggest = LibrarySpell.function(library, "Hunspell_suggest", INT, POINTER, POINTER, POINTER)
    private val freeList = LibrarySpell.function(library, "Hunspell_free_list", INT, POINTER, POINTER, INT)
    private val add = LibrarySpell.function(library, "Hunspell_add", INT, POINTER, POINTER)

    @Synchronized
    override fun misspelled(word: String): Boolean = MemoryStack.stackPush().use { stack ->
        spell.call(handle, MemoryUtil.memAddress(stack.UTF8(word))).toInt() == 0
    }

    @Synchronized
    override fun suggestions(word: String, limit: Int): List<String> = MemoryStack.stackPush().use { stack ->
        val list = stack.mallocPointer(1)
        val count = suggest.call(handle, MemoryUtil.memAddress(list), MemoryUtil.memAddress(stack.UTF8(word))).toInt()
        val found = LibrarySpell.strings(list.get(0), count, limit)
        freeList.call(handle, MemoryUtil.memAddress(list), count.toLong())
        found
    }

    @Synchronized
    override fun addToDictionary(word: String) {
        MemoryStack.stackPush().use { stack -> add.call(handle, MemoryUtil.memAddress(stack.UTF8(word))) }
        personal?.add(word)
    }

    companion object {
        /** The checker over `<language>.aff` and `.dic` found in [directories], or null where Hunspell or the dictionary is not there. */
        fun open(language: String, directories: List<Path>, personal: DesktopDictionary?): HunspellChecker? {
            val library = LibrarySpell.library("libhunspell-1.7.so.0", "libhunspell-1.8.so.0", "libhunspell.so") ?: return null
            val names = listOf(language, language.substringBefore('_') + "_" + language.substringAfter('_', "").uppercase(), "en_US").distinct()
            val (aff, dic) = names.firstNotNullOfOrNull { name ->
                directories.firstNotNullOfOrNull { directory ->
                    val aff = directory.resolve("$name.aff")
                    val dic = directory.resolve("$name.dic")
                    if (Files.isRegularFile(aff) && Files.isRegularFile(dic)) aff to dic else null
                }
            } ?: return null
            val create = LibrarySpell.function(library, "Hunspell_create", POINTER, POINTER, POINTER)
            val handle = MemoryStack.stackPush().use { stack ->
                create.call(MemoryUtil.memAddress(stack.UTF8(aff.toString())), MemoryUtil.memAddress(stack.UTF8(dic.toString())))
            }
            if (handle == MemoryUtil.NULL) return null
            val checker = HunspellChecker(library, handle, personal)
            for (word in personal?.let { kotlinx.coroutines.runBlocking { it.words() } }.orEmpty()) MemoryStack.stackPush().use { stack -> checker.add.call(handle, MemoryUtil.memAddress(stack.UTF8(word))) }
            return checker
        }
    }
}
