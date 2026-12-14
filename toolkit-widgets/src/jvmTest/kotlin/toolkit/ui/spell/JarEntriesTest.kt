package toolkit.ui.spell

import java.io.File
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The central directory read from a jar's bytes names what the JVM's zip reader names. */
class JarEntriesTest {
    @Test
    fun aJarsEntriesAreTheJvmsZipReaders() {
        val jar = File(kotlin.Unit::class.java.protectionDomain.codeSource.location.toURI())
        val java = ZipFile(jar).use { zip -> zip.entries().asSequence().map { it.name }.toList() }
        assertTrue(java.size > 100, "${java.size} entries in $jar")
        assertEquals(java, zipEntryNames(jar.readBytes()))
        assertEquals(emptyList(), zipEntryNames(ByteArray(100)))
    }
}
