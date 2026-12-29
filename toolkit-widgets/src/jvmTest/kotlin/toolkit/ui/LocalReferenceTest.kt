package toolkit.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Kotlin/Native calls two references to a function in a composable equal, whatever each of them holds. Compose then keeps the
 * first, which goes on with the values of its time: keys that no longer answer, in native programs only. A lambda is told apart.
 */
class LocalReferenceTest {
    @Test
    fun noComposableHandsOnAReferenceToItsOwnFunction() {
        val modules = File("..").listFiles { file -> File(file, "src").isDirectory }.orEmpty()
        val sources = modules.flatMap { module -> File(module, "src").walk().filter { it.extension == "kt" && "Test" !in it.path.substringBefore("kotlin/") } }
        assertTrue(sources.size > 200, "the modules are beside ${File("").absolutePath}")
        assertEquals(emptyList(), sources.flatMap { file -> references(file.readLines()).map { "${file.name}:$it" } })
    }

    @Test
    fun oneIsFound() = assertEquals(listOf("4 ::hears"), references(listOf("@Composable", "fun Part() {", "    fun hears(key: Int) = key", "    Box(Modifier.onKey(::hears))", "}")))

    private fun references(lines: List<String>): List<String> = buildList {
        var at = 0
        while (at < lines.size) {
            val line = lines[at]
            if (line.isEmpty() || line[0].isWhitespace() || !FUNCTION.containsMatchIn(line)) {
                at++
                continue
            }
            val end = (at until lines.size).firstOrNull { it > at && lines[it].startsWith("}") } ?: lines.lastIndex
            val body = at..end
            if ((maxOf(0, at - 4)..at).any { "@Composable" in lines[it] }) {
                val own = body.drop(1).mapNotNull { OWN.find(lines[it])?.groupValues?.get(1) }.toSet()
                for (of in body) REFERENCE.findAll(lines[of]).filter { it.groupValues[1] in own }.forEach { add("${of + 1} ${it.value}") }
            }
            // A function of one line has no closing brace of its own.
            at = if (line.trimEnd().endsWith("{") || line.trimEnd().endsWith("(")) end + 1 else at + 1
        }
    }

    private companion object {
        val FUNCTION = Regex("\\bfun\\b")
        val OWN = Regex("^\\s+(?:suspend )?fun (?:<[^>]*> )?(\\w+)\\(")
        val REFERENCE = Regex("(?<![\\w>)\\]?])::(\\w+)\\b")
    }
}
