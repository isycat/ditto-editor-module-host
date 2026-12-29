package com.isycat.editormodule.frame

import java.io.File
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * On the web a class' `$stable` is 0 until something at the top level of its file has been read, and 8 from then on: a page
 * that composes such a class across that moment stops with a ClassCastException. The JVM's classes of this module and of
 * those it stands on tell which ones it can happen to: a public class of common code that isn't stable, in a file that sets
 * something as it is first used.
 */
class StableOnWebTest {
    /** A module's classes by their names within it, each file's text one letter for a byte. */
    private fun classes(of: File): Map<String, String> = if (of.isDirectory) {
        of.walk().filter { it.extension == "class" }.associate { it.relativeTo(of).invariantSeparatorsPath to it.readText(Charsets.ISO_8859_1) }
    } else {
        ZipFile(of).use { zip -> zip.entries().asSequence().filter { it.name.endsWith(".class") }.associate { it.name to zip.getInputStream(it).readBytes().toString(Charsets.ISO_8859_1) } }
    }

    @Test
    fun noPublicClassChangesItsStabilityAsItsFileIsFirstUsed() {
        val repository = File("..").canonicalFile
        val changing = mutableListOf<String>()
        var seen = 0
        for (path in System.getProperty("java.class.path").split(File.pathSeparator).map { File(it).canonicalFile }) {
            if (!path.exists() || !path.startsWith(repository)) continue
            val module = path.relativeTo(repository).invariantSeparatorsPath.substringBefore('/')
            // An internal class is public to the JVM, so the sources tell which are: other modules alone ask for `$stable` this way.
            val shown = File(repository, "$module/src/commonMain/kotlin").walk().filter { it.extension == "kt" }
                .flatMap { file -> PUBLIC.findAll(file.readText()).map { it.groupValues[1] } }.toSet()
            val texts = classes(path).filterKeys { '$' !in it }
            fun source(name: String) = SOURCE.find(texts.getValue(name))?.let { name.substringBeforeLast('/') + "/" + it.value }
            val sets = texts.keys.filter { it.endsWith("Kt.class") && "<clinit>" in texts.getValue(it) }.mapNotNullTo(HashSet(), ::source)
            for (name in texts.keys) {
                if (name.endsWith("Kt.class") || name.substringAfterLast('/').removeSuffix(".class") !in shown || source(name) !in sets) continue
                seen++
                val stable = Class.forName(name.removeSuffix(".class").replace('/', '.')).declaredFields.find { it.name == "\$stable" }
                if (stable?.getInt(null) == 8) changing += name.removeSuffix(".class").replace('/', '.')
            }
        }
        assertTrue(seen > 10, "classes looked at: $seen")
        assertEquals(emptyList(), changing.sorted(), "mark these @Stable or @Immutable, or move what their files set to another file")
    }

    private companion object {
        val PUBLIC = Regex("""(?m)^(?:@.* )?(?:(?:public|open|abstract|data|sealed|expect) )*class (\w+)""")
        val SOURCE = Regex("""\w+\.kt(?=\W)""")
    }
}
