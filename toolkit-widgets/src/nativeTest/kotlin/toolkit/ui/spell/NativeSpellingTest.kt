package toolkit.ui.spell

import kotlinx.coroutines.runBlocking
import toolkit.files.walk
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.OsFamily
import kotlin.native.Platform
import toolkit.files.systemFiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The system's checker and a project's words, natively. */
@OptIn(ExperimentalNativeApi::class)
class NativeSpellingTest {
    @Test
    fun theSystemsCheckerFindsAMisspellingAndSuggests() {
        val checker = systemSpellChecker()
        // Windows and macOS always have theirs; a Linux machine without Enchant or Hunspell has none.
        if (checker == null && Platform.osFamily == OsFamily.LINUX) return
        checker!!
        assertFalse(checker.misspelled("cat"), checker.name)
        assertTrue(checker.misspelled("teh"), checker.name)
        assertTrue(checker.suggestions("teh").any { it.equals("the", ignoreCase = true) }, "${checker.name}: ${checker.suggestions("teh")}")
    }

    @Test
    fun aProjectsWordsAreItsNamesPartsNotItsCommentsOrBuildOutput() = runBlocking {
        // A program names its product first thing; the product's own directory is never read.
        runCatching { toolkit.files.Product.start("toolkit-test", "isycat") }
        val root = systemFiles.temporaryDirectory("project-words")
        try {
            systemFiles.write(root.resolve("src/SkinnedMeshRetargeter.kt"), "class Retargeter { val blend_space = 1 } // commentword \"stringword\"".encodeToByteArray())
            systemFiles.write(root.resolve("build/Generated.kt"), "val builtword = 1".encodeToByteArray())
            systemFiles.write(root.resolve("assets/texelpass.png"), byteArrayOf(1))
            val words = ProjectWords.of(root)
            for (word in listOf("skinned", "mesh", "retargeter", "blend", "space", "texelpass")) assertTrue(word in words, "$word in $words")
            for (word in listOf("commentword", "stringword", "builtword", "generated")) assertFalse(word in words, "$word in $words")
        } finally {
            for (entry in systemFiles.walk(root).reversed()) systemFiles.delete(entry.path)
            systemFiles.delete(root)
        }
    }
}
