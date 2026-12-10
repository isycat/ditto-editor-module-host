package toolkit.ui.spell

import org.junit.Assume
import org.lwjgl.system.Library
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.Platform
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.UINT
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Whether the editors mark only words Windows itself marks, on Windows alone (skipped elsewhere). Windows' own text
 * controls hand the whole text to `ISpellChecker::Check` and underline the errors it returns; the editors find words
 * themselves ([SpellWords]), let the trade's words through ([SpellSession]) and ask the checker of one language about
 * the rest. This test does both over the same prose and
 * writes what differs, with the languages the person has set (Settings ▸ Time & language), the language the editors'
 * checker opened, and the person's user dictionary, to `build/reports/spell/windows-spell.txt` (or the file
 * `TOOLKIT_SPELL_REPORT` names). It never adds a word to the user dictionary.
 */
class WindowsSpellMatchTest {
    @Test
    fun theEditorsMarkTheWordsWindowsMarks() {
        Assume.assumeTrue("Windows", Platform.get() == Platform.WINDOWS)
        val ours = WindowsChecker.open()
        Assume.assumeTrue("a language with a checker is installed", ours != null)
        ours!!
        val report = StringBuilder()
        val calls = WindowsChecker.Calls()
        calls.join()
        val os = Os(calls)

        val locale = os.userLocale()
        val profile = os.profileLanguages()
        val ui = os.uiLanguages()
        val keyboard = os.keyboardLanguage()
        val factory = calls.make(WindowsChecker.CLSID_SPELL_CHECKER_FACTORY, WindowsChecker.IID_SPELL_CHECKER_FACTORY)
        val supported = os.supportedLanguages(factory)
        report.appendLine("user locale (GetUserDefaultLocaleName): $locale")
        report.appendLine("language list (Settings, User Profile\\Languages): $profile")
        report.appendLine("display languages (GetUserPreferredUILanguages): $ui")
        report.appendLine("keyboard language (GetKeyboardLayout): $keyboard")
        report.appendLine("languages with a checker (ISpellCheckerFactory::SupportedLanguages): $supported")
        report.appendLine("the editors' checker opened: ${os.languageTag(ours.checker)}")

        // A checker for each language the person has set, as Windows' own controls may use any of them.
        val tags = (profile + listOf(locale) + ui + listOfNotNull(keyboard)).distinct().filter { it in supported }
        val byLanguage = tags.associateWith { os.checker(factory, it) }.filterValues { it != MemoryUtil.NULL }

        val texts = sample()
        val oursMarked = sortedMapOf<String, Int>()
        val osMarked = sortedMapOf<String, MutableMap<String, Int>>()
        val session = SpellSession(ours)
        for (line in texts) {
            for (word in session.check(line)) oursMarked.merge(word.text, 1, Int::plus)
            for ((tag, checker) in byLanguage) for ((word, action) in os.check(checker, line)) osMarked.getOrPut(tag) { sortedMapOf() }.merge("$word ($action)", 1, Int::plus)
        }
        val ourTag = os.languageTag(ours.checker)
        val osSame = osMarked[ourTag].orEmpty().keys.map { it.substringBeforeLast(" (") }.toSet()
        report.appendLine()
        report.appendLine("lines checked: ${texts.size}")
        report.appendLine("marked by the editors: ${oursMarked.size} words: ${oursMarked.keys}")
        for ((tag, marked) in osMarked) report.appendLine("marked by Windows' Check, whole text, $tag: ${marked.size}: ${marked.keys}")
        report.appendLine("editors mark, Windows ($ourTag) does not: ${oursMarked.keys - osSame}")
        report.appendLine("Windows ($ourTag) marks, the editors' layer lets through (technical, project, names, compounds): ${osSame - oursMarked.keys}")

        report.appendLine()
        report.appendLine("by language (misspelled?):")
        for (word in PROBES) report.appendLine("  $word: ours ${ours.misspelled(word)}; " + byLanguage.entries.joinToString { (tag, c) -> "$tag ${os.misspelledWord(c, word)}" })
        report.appendLine("suggestions for 'recieve': ours ${ours.suggestions("recieve")}; " + byLanguage.entries.joinToString { (tag, c) -> "$tag ${os.suggestions(c, "recieve")}" })

        report.appendLine()
        val spelling = File(System.getenv("APPDATA").orEmpty(), "Microsoft/Spelling")
        report.appendLine("user dictionaries ($spelling):")
        spelling.listFiles()?.sortedBy { it.name }?.forEach { directory ->
            for (file in directory.listFiles().orEmpty().sortedBy { it.name }) {
                val words = readDictionary(file)
                val flagged = if (file.name == "default.dic" && directory.name.equals(ourTag, ignoreCase = true)) words.filter { ours.misspelled(it) } else emptyList()
                report.appendLine("  ${directory.name}/${file.name}: ${words.size} entries" + if (flagged.isNotEmpty()) "; flagged by ours: $flagged" else "")
            }
        }

        val out = System.getenv("TOOLKIT_SPELL_REPORT")?.let(::File) ?: File("build/reports/spell/windows-spell.txt")
        out.parentFile?.mkdirs()
        out.writeText(report.toString())
        println(report)
        byLanguage.values.forEach(calls::release)
        calls.release(factory)
        // The layer only lets words through: every word the editors mark, Windows' own Check marks too.
        assertTrue((oursMarked.keys - osSame).isEmpty(), "the editors mark words Windows does not; see $out\n$report")
        // A word written twice running, which Windows offers to delete, the editors mark too.
        val repeated = osMarked[ourTag].orEmpty().keys.filter { it.endsWith(" (delete)") }.map { it.substringBeforeLast(" (") }
        assertTrue((repeated - oursMarked.keys).isEmpty(), "Windows marks repeated words the editors do not: ${repeated - oursMarked.keys}; see $out")
    }

    private fun readDictionary(file: File): List<String> {
        val bytes = file.readBytes()
        val text = if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE) else String(bytes, Charsets.UTF_8)
        return text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith('#') }
    }

    private fun sample(): List<String> {
        val docs = listOf("../docs/process.md", "../docs/ux-standards.md", "../docs/editor.md").map(::File).filter(File::isFile)
        return (docs.flatMap { it.readLines() } + PROSE).map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("```") }
    }

    /** The calls the comparison makes of Windows, through the same COM tables the checker calls. */
    private class Os(private val calls: WindowsChecker.Calls) {
        private val kernel = Library.loadNative(WindowsChecker::class.java, "org.lwjgl", "kernel32")
        private val user = Library.loadNative(WindowsChecker::class.java, "org.lwjgl", "user32")
        private val advapi = Library.loadNative(WindowsChecker::class.java, "org.lwjgl", "advapi32")

        private fun fn(library: org.lwjgl.system.SharedLibrary, name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type) =
            NativeFunction(library.getFunctionAddress(name), returns, *arguments)

        /** Method [slot] of the object at [objectAddress], called with it first, then [arguments] (pointers or 32-bit counts as [types] say). */
        private fun vcall(objectAddress: Long, slot: Int, types: List<NativeFunction.Type>, vararg arguments: Long): Int {
            val address = MemoryUtil.memGetAddress(MemoryUtil.memGetAddress(objectAddress) + slot * 8L)
            return NativeFunction(address, INT, POINTER, *types.toTypedArray()).call(objectAddress, *arguments).toInt()
        }

        fun userLocale(): String = MemoryStack.stackPush().use { stack ->
            val buffer = stack.malloc(2 * 85)
            fn(kernel, "GetUserDefaultLocaleName", INT, POINTER, INT).call(MemoryUtil.memAddress(buffer), 85L)
            MemoryUtil.memUTF16(MemoryUtil.memAddress(buffer))
        }

        fun profileLanguages(): List<String> = MemoryStack.stackPush().use { stack ->
            val size = stack.mallocInt(1).put(0, 4096)
            val data = stack.malloc(4096)
            val result = fn(advapi, "RegGetValueW", INT, POINTER, POINTER, POINTER, UINT, POINTER, POINTER, POINTER).call(
                HKEY_CURRENT_USER, MemoryUtil.memAddress(stack.UTF16("Control Panel\\International\\User Profile")),
                MemoryUtil.memAddress(stack.UTF16("Languages")), RRF_RT_REG_MULTI_SZ, MemoryUtil.NULL, MemoryUtil.memAddress(data), MemoryUtil.memAddress(size),
            ).toInt()
            if (result != 0) listOf("(none: error $result)") else multiString(MemoryUtil.memAddress(data))
        }

        fun uiLanguages(): List<String> = MemoryStack.stackPush().use { stack ->
            val count = stack.mallocInt(1)
            val size = stack.mallocInt(1).put(0, 2048)
            val data = stack.malloc(4096)
            val ok = fn(kernel, "GetUserPreferredUILanguages", INT, UINT, POINTER, POINTER, POINTER)
                .call(MUI_LANGUAGE_NAME, MemoryUtil.memAddress(count), MemoryUtil.memAddress(data), MemoryUtil.memAddress(size)).toInt()
            if (ok == 0) emptyList() else multiString(MemoryUtil.memAddress(data))
        }

        fun keyboardLanguage(): String? = MemoryStack.stackPush().use { stack ->
            val layout = fn(user, "GetKeyboardLayout", POINTER, UINT).call(0L)
            val buffer = stack.malloc(2 * 85)
            val n = fn(kernel, "LCIDToLocaleName", INT, UINT, POINTER, INT, UINT).call(layout and 0xFFFF, MemoryUtil.memAddress(buffer), 85L, 0L)
            if (n > 0L) MemoryUtil.memUTF16(MemoryUtil.memAddress(buffer)) else null
        }

        private fun multiString(address: Long): List<String> {
            val found = ArrayList<String>()
            var at = address
            while (true) {
                val s = MemoryUtil.memUTF16(at)
                if (s.isEmpty()) break
                found += s
                at += (s.length + 1) * 2L
            }
            return found
        }

        fun supportedLanguages(factory: Long): List<String> = MemoryStack.stackPush().use { stack ->
            val enumerator = stack.mallocPointer(1)
            if (vcall(factory, 3, listOf(POINTER), MemoryUtil.memAddress(enumerator)) < 0) return emptyList()
            strings(enumerator.get(0))
        }

        private fun strings(enumerator: Long): List<String> = MemoryStack.stackPush().use { stack ->
            val found = ArrayList<String>()
            val one = stack.mallocPointer(1)
            val fetched = stack.mallocInt(1)
            while (found.size < 64 && vcall(enumerator, 3, listOf(UINT, POINTER, POINTER), 1L, MemoryUtil.memAddress(one), MemoryUtil.memAddress(fetched)) == 0 && fetched.get(0) == 1) {
                found += MemoryUtil.memUTF16(one.get(0))
                calls.free(one.get(0))
            }
            calls.release(enumerator)
            found
        }

        fun checker(factory: Long, tag: String): Long = MemoryStack.stackPush().use { stack ->
            val made = stack.mallocPointer(1)
            if (vcall(factory, 5, listOf(POINTER, POINTER), MemoryUtil.memAddress(stack.UTF16(tag)), MemoryUtil.memAddress(made)) < 0) MemoryUtil.NULL else made.get(0)
        }

        fun languageTag(checker: Long): String = MemoryStack.stackPush().use { stack ->
            val tag = stack.mallocPointer(1)
            if (vcall(checker, 3, listOf(POINTER), MemoryUtil.memAddress(tag)) < 0) return "?"
            MemoryUtil.memUTF16(tag.get(0)).also { calls.free(tag.get(0)) }
        }

        /** The errors `ISpellChecker::Check` finds in [text]: each word and its corrective action. */
        fun check(checker: Long, text: String): List<Pair<String, String>> = MemoryStack.stackPush().use { stack ->
            val errors = stack.mallocPointer(1)
            if (vcall(checker, 4, listOf(POINTER, POINTER), MemoryUtil.memAddress(stack.UTF16(text)), MemoryUtil.memAddress(errors)) < 0) return emptyList()
            val found = ArrayList<Pair<String, String>>()
            val error = stack.mallocPointer(1)
            val value = stack.mallocInt(1)
            while (vcall(errors.get(0), 3, listOf(POINTER), MemoryUtil.memAddress(error)) == 0) {
                val e = error.get(0)
                vcall(e, 3, listOf(POINTER), MemoryUtil.memAddress(value)); val start = value.get(0)
                vcall(e, 4, listOf(POINTER), MemoryUtil.memAddress(value)); val length = value.get(0)
                vcall(e, 5, listOf(POINTER), MemoryUtil.memAddress(value)); val action = ACTIONS.getOrElse(value.get(0)) { "action ${value.get(0)}" }
                found += text.substring(start, (start + length).coerceAtMost(text.length)) to action
                calls.release(e)
            }
            calls.release(errors.get(0))
            found
        }

        fun misspelledWord(checker: Long, word: String): Boolean = check(checker, word).isNotEmpty()

        fun suggestions(checker: Long, word: String): List<String> = MemoryStack.stackPush().use { stack ->
            val enumerator = stack.mallocPointer(1)
            if (vcall(checker, 5, listOf(POINTER, POINTER), MemoryUtil.memAddress(stack.UTF16(word)), MemoryUtil.memAddress(enumerator)) < 0) return emptyList()
            strings(enumerator.get(0)).take(8)
        }
    }

    companion object {
        private const val HKEY_CURRENT_USER = -2147483647L // (HKEY)(LONG)0x80000001, sign-extended
        private const val RRF_RT_REG_MULTI_SZ = 0x20L
        private const val MUI_LANGUAGE_NAME = 0x8L
        private val ACTIONS = listOf("none", "suggest", "replace", "delete")
        private val PROBES = listOf("colour", "color", "organise", "organize", "realise", "theatre", "center", "centre", "recieve", "teh", "don't", "sample", "Kotlin", "Isabella")
        private val PROSE = listOf(
            "The colour of the theatre's centre was organised so that we'd realise its behaviour.",
            "I recieve teh letter and definately beleive it's seperate from the the other one.",
            "Don't re-open the well-known editor; it's a state-of-the-art tool.",
            "Kotlin, Vulkan and Slang compile shaders; sample renders them on Windows, Linux and macOS.",
            // A one-letter word written twice running, which the editors mark as Windows is taken to.
            "It was a a good day.",
        )
    }
}
