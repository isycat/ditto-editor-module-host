package toolkit.libraries

import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.readBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativeLibrariesTest {
    private val scratch = Files.createTempDirectory("toolkit-libraries")
    private val file = System.mapLibraryName("moonshine-probe")
    private val resource = "moonshine/probe/native/${NativeLibraries.platform()}/$file"
    private val bytes = ByteArray(4096) { it.toByte() }

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    @Test
    fun aPackagedAppLoadsFromItsDirectoryAndNowhereElse() {
        val app = Files.createDirectories(scratch.resolve("app"))
        val loader = jarred()
        assertNull(NativeLibraries.file(loader, "moonshine/probe/native", "moonshine-probe", emptyList(), app, project()), "not in the app directory: none, though a jar holds it")
        Files.write(app.resolve(file), bytes)
        assertEquals(app.resolve(file), NativeLibraries.file(loader, "moonshine/probe/native", "moonshine-probe", emptyList(), app, project()))
    }

    @Test
    fun aClassPathDirectoryIsLoadedFromInPlace() {
        val directory = scratch.resolve("classes")
        Files.createDirectories(directory.resolve(resource).parent)
        Files.write(directory.resolve(resource), bytes)
        val loader = URLClassLoader(arrayOf(directory.toUri().toURL()), null)
        assertEquals(directory.resolve(resource).toRealPath(), NativeLibraries.file(loader, "moonshine/probe/native", "moonshine-probe", emptyList(), null, project())?.toRealPath())
    }

    @Test
    fun aJarsLibraryIsCopiedIntoTheProjectsBuildDirectoryOnly() {
        val project = project()
        val loader = jarred(beside = "moonshine-probe.pdb")
        val first = NativeLibraries.file(loader, "moonshine/probe/native", "moonshine-probe", listOf("moonshine-probe.pdb"), null, project)!!
        assertTrue(first.startsWith(project.resolve(NativeLibraries.BUILD_DIRECTORY)), "$first is in $project's build directory")
        assertContentEquals(bytes, first.readBytes())
        assertTrue(Files.isRegularFile(first.resolveSibling("moonshine-probe.pdb")), "its symbols beside it")
        val modified = Files.getLastModifiedTime(first)
        assertEquals(first, NativeLibraries.file(loader, "moonshine/probe/native", "moonshine-probe", listOf("moonshine-probe.pdb"), null, project))
        assertEquals(modified, Files.getLastModifiedTime(first), "a copy there already is loaded as it is")
    }

    @Test
    fun aJarsLibraryOutsideAnyGradleProjectIsWrittenNowhere() {
        val outside = Files.createDirectories(scratch.resolve("outside"))
        val failure = assertFailsWith<IllegalStateException> { NativeLibraries.file(jarred(), "moonshine/probe/native", "moonshine-probe", emptyList(), null, outside) }
        assertTrue("no Gradle project" in failure.message.orEmpty(), failure.message)
        assertEquals(emptyList(), Files.list(outside).use { it.toList() })
    }

    @Test
    fun aLibraryTheBuildDoesNotCarryIsNone() {
        assertNull(NativeLibraries.file(URLClassLoader(arrayOf(), null), "moonshine/probe/native", "moonshine-probe", emptyList(), null, project()))
    }

    /** A Gradle project's directory, as a game's own build runs its tests and its runs from. */
    private fun project(): Path = Files.createDirectories(scratch.resolve("game")).also { Files.writeString(it.resolve("build.gradle.kts"), "") }

    /** A class loader over a jar holding the probe library, and [beside] next to it. */
    private fun jarred(beside: String? = null): ClassLoader {
        val jar = scratch.resolve("probe-native.jar")
        if (!Files.exists(jar)) ZipOutputStream(Files.newOutputStream(jar)).use { out ->
            out.putNextEntry(ZipEntry(resource)); out.write(bytes); out.closeEntry()
            beside?.let { out.putNextEntry(ZipEntry(resource.substringBeforeLast('/') + "/$it")); out.write(byteArrayOf(1, 2, 3)); out.closeEntry() }
        }
        return URLClassLoader(arrayOf(jar.toUri().toURL()), null)
    }
}
