package toolkit.shell

import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The directory every program shares for Explorer's previews, and what earlier hosts left in the system's application data, in directories of the test's own. */
class WindowsThumbnailerTest {
    // Among the build's own files: Windows' temporary directory is in AppData, where no library is left registered.
    private val root: FilePath = Disk.absolute(FilePath.of("build/tmp/sample-thumbnailer-${kotlin.random.Random.nextLong().toULong()}")).also(Disk::makeDirectories)
    private val local = root.resolve("AppData/Local")
    private val old = local.resolve("ditto")
    private val oldLibrary = old.resolve("shell/toolkit-thumbnailer.dll")
    private val shared = WindowsThumbnailer.directory(root)
    private val library = shared.resolve("shell/toolkit-thumbnailer.dll")
    private val preview = "ab".repeat(32) + ".png"

    @AfterTest
    fun cleanUp() = remove(root)

    private fun remove(path: FilePath) {
        if (Disk.stat(path)?.kind == FileKind.DIRECTORY) for (inside in Disk.list(path)) remove(inside.path)
        Disk.delete(path)
    }

    private fun dll(version: Int, rest: String = "") = "MZ..toolkit-thumbnailer version $version\u0000$rest".encodeToByteArray()
    private val before = "MZ..the one that has AppData in it".encodeToByteArray()

    private fun leftByAnEarlierHost() {
        Disk.write(oldLibrary, before)
        Disk.write(old.resolve("thumbnails/$preview"), byteArrayOf(1))
        Disk.write(old.resolve("thumbnails/$preview.12.tmp.png"), byteArrayOf(1))
        Disk.write(old.resolve("thumbnails/thumb-7.tmp"), byteArrayOf(1))
    }

    @Test
    fun theLibrarysVersionIsReadFromIt() {
        assertEquals(1, WindowsThumbnailer.version(before))
        assertEquals(1, WindowsThumbnailer.version(byteArrayOf(1)))
        assertEquals(12, WindowsThumbnailer.version(dll(12)))
    }

    @Test
    fun anOlderProgramLeavesANewerLibrary() {
        assertEquals(library, WindowsThumbnailer.install(dll(3), directory = shared))
        assertEquals(library, WindowsThumbnailer.install(dll(2), directory = shared))
        assertContentEquals(dll(3), Disk.read(library))
        WindowsThumbnailer.install(dll(4), directory = shared)
        assertContentEquals(dll(4), Disk.read(library))
        WindowsThumbnailer.install(dll(4, "another build"), directory = shared)
        assertContentEquals(dll(4, "another build"), Disk.read(library))
        assertEquals(listOf(library), Disk.list(shared.resolve("shell")).map { it.path })
    }

    @Test
    fun oneAnotherProgramKeepsStaysRegisteredUnlessItIsOlderOrGoneOrInApplicationData() {
        val theirs = root.resolve(".sample/shell/toolkit-thumbnailer.dll")
        Disk.write(theirs, dll(2))
        assertEquals(theirs, WindowsThumbnailer.install(dll(2), theirs.text, shared))
        assertNull(Disk.kind(library), "nothing is written that nobody loads")
        assertEquals(library, WindowsThumbnailer.install(dll(3), theirs.text, shared))
        Disk.delete(theirs)
        assertEquals(library, WindowsThumbnailer.install(dll(2), theirs.text, shared))
        Disk.write(oldLibrary, dll(9))
        assertEquals(library, WindowsThumbnailer.install(dll(2), oldLibrary.text, shared))
    }

    @Test
    fun whatAnEarlierHostLeftMovesOutOfApplicationData() {
        leftByAnEarlierHost()
        var registered = oldLibrary.text.replace('/', '\\')
        assertTrue(WindowsThumbnailer.leaveAppData(local, registered, dll(2), shared) { registered = it })
        assertEquals(library, FilePath.of(registered))
        assertFalse('/' in registered)
        assertContentEquals(dll(2), Disk.read(library))
        assertNull(Disk.kind(old), "the directory goes with the last of it")
        assertEquals(FileKind.DIRECTORY, Disk.kind(local))
        assertFalse(WindowsThumbnailer.leaveAppData(local, registered, dll(2), shared) { error("so already") })
    }

    @Test
    fun whatTheHostDidNotNameStays() {
        leftByAnEarlierHost()
        val others = listOf("icons/sample-doc.ico", "shell/sample.txt", "thumbnails/holiday.png", "thumbnails/$preview.txt", "sample-stamp.txt").map(old::resolve)
        for (other in others) Disk.write(other, byteArrayOf(1))
        WindowsThumbnailer.leaveAppData(local, library.text, dll(2), shared) { error("it is registered elsewhere already") }
        for (other in others) assertEquals(FileKind.FILE, Disk.kind(other), other.text)
        assertNull(Disk.kind(oldLibrary))
        assertEquals(setOf("holiday.png", "$preview.txt"), Disk.list(old.resolve("thumbnails")).map { it.path.name }.toSet())
    }

    @Test
    fun aProgramWithoutTheLibraryLeavesTheRegisteredOneWhole() {
        leftByAnEarlierHost()
        assertFalse(WindowsThumbnailer.leaveAppData(local, oldLibrary.text, null, shared) { error("it has none to register") })
        assertEquals(FileKind.FILE, Disk.kind(oldLibrary))
        assertEquals(3, Disk.list(old.resolve("thumbnails")).size)
        // Registered nowhere, it is of no use to anyone.
        assertFalse(WindowsThumbnailer.leaveAppData(local, null, null, shared) { error("nothing was registered") })
        assertNull(Disk.kind(old))
    }
}
