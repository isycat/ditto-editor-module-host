package toolkit.text

import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The translations jars ship and a person's own directory of them, as a program reads them at its start. */
class ShippedCatalogsTest {
    @AfterTest
    fun english() {
        Languages.current = English
    }

    private fun id(text: String) = messageId(text, null)

    private fun shipped(vararg languages: Pair<String, String>): URLClassLoader {
        val root = Files.createTempDirectory("shipped")
        val text = root.resolve("toolkit/text").createDirectories()
        text.resolve("languages").writeText(languages.joinToString("\n") { it.first })
        for ((code, file) in languages) text.resolve("$code.ftl").writeText(file)
        return URLClassLoader(arrayOf(root.toUri().toURL()), null)
    }

    private fun own(vararg files: Pair<String, String>): Path = Files.createTempDirectory("own").also { for ((name, file) in files) it.resolve(name).writeText(file) }

    @Test
    fun eachIsOfferedByItsNameAndShownAsItIsChosen() {
        shipped(
            "sv-x-ship" to "language-name = Svenska\n${id("Save")} = Spara\n",
            "da-x-ship" to "language-name = Dansk\n${id("Save")} = Gem\n",
        ).use { Languages.addShipped(it) }
        val problems = Languages.addDirectory(own("sv-x-ship.ftl" to "${id("Save")} = Bevara\n", "fi-x-ship.ftl" to "language-name = Suomi\n${id("Save")} = Tallenna\n${id("Open")} = { \n"))
        assertEquals(listOf("Dansk", "Suomi", "Svenska"), Languages.available.filter { it.code.endsWith("-x-ship") }.map { it.name })
        assertEquals(listOf("fi-x-ship.ftl"), problems.map { it.first.fileName.toString() })
        assertTrue(problems.single().second.isNotBlank())
        val said = listOf("sv-x-ship", "da-x-ship", "fi-x-ship", "en").map { code ->
            Languages.current = Languages.named(code)!!
            "Save".loc
        }
        assertEquals(listOf("Bevara", "Gem", "Tallenna", "Save"), said)
    }
}
