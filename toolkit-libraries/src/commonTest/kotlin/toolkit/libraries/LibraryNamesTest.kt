package toolkit.libraries

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryNamesTest {
    @Test
    fun eachSystemNamesALibraryAsItsLoaderDoes() {
        assertEquals("ditto-ide.dll", libraryFileName("windows", "ditto-ide"))
        assertEquals("libditto-ide.dylib", libraryFileName("macos", "ditto-ide"))
        assertEquals("libditto-ide.so", libraryFileName("linux", "ditto-ide"))
    }

    @Test
    fun thePlatformIsOneTheBuildNamesADirectoryFor() {
        val platform = NativeLibraries.platform()
        assertTrue(platform in setOf("windows-x86_64", "windows-aarch64", "linux-x86_64", "linux-aarch64", "macos-x86_64", "macos-aarch64"), platform)
        assertEquals(libraryFileName(platform.substringBefore('-'), "probe"), NativeLibraries.fileName("probe"))
    }
}
