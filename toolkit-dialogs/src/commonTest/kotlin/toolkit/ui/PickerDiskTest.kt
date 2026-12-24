package toolkit.ui

import com.isycat.compose.ditto.FileBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.shown
import toolkit.files.userHome
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** The computer's files as the shared file picker reads them: rows, names, renaming, typed paths and where it starts. */
class PickerDiskTest {
    private val root: FilePath = Disk.temporaryDirectory("sample-picker-disk")
    private val disk = PickerDisk(io = Dispatchers.Unconfined)

    init {
        Disk.makeDirectories(root.resolve("plants"))
        Disk.makeDirectories(root.resolve(".git"))
        for (name in listOf("Birch.plant", "plant 2.plant", "plants/ash.plant")) Disk.write(root.resolve(name), name.encodeToByteArray())
    }

    @AfterTest
    fun cleanUp() {
        delete(root)
        PickerDisk.last = null
    }

    private fun delete(path: FilePath) {
        if (Disk.kind(path) == FileKind.DIRECTORY) Disk.entries(path).forEach { delete(it.path) }
        Disk.delete(path)
    }

    private fun at(name: String) = root.resolve(name).shown

    @Test
    fun rowsSayWhatTheyAre() = runTest {
        val rows = disk.list(root.shown).associateBy { it.name }
        assertEquals(setOf("plants", ".git", "Birch.plant", "plant 2.plant"), rows.keys)
        assertTrue(rows.getValue("plants").directory)
        assertEquals(11L, rows.getValue("Birch.plant").size)
        assertEquals(at("Birch.plant"), rows.getValue("Birch.plant").path)
        if (toolkit.files.shownSeparator == "/") assertTrue(rows.getValue(".git").hidden)
        assertTrue(disk.list(null).isNotEmpty(), "the drives")
        assertNull(disk.entry(at("gone")))
        assertEquals(true, disk.entry(at("plants"))?.directory)
    }

    @Test
    fun aDirectoryThatCannotBeReadSaysWhy() = runTest {
        assertEquals("it is no longer there", assertFailsWith<Exception> { disk.list(at("gone")) }.message)
    }

    @Test
    fun aNameThatIsThereIsNotTaken() = runTest {
        assertEquals(at("Silver birch.plant"), disk.rename(at("Birch.plant"), "Silver birch.plant"))
        assertEquals("plant 2.plant is already there", assertFailsWith<Exception> { disk.rename(at("Silver birch.plant"), "plant 2.plant") }.message)
        // Only its case changed, it is renamed, also where names ignore case and the new name is the same file.
        assertEquals(at("silver birch.plant"), disk.rename(at("Silver birch.plant"), "silver birch.plant"))
        assertEquals(listOf("silver birch.plant"), disk.list(root.shown).map { it.name }.filter { it.equals("silver birch.plant", ignoreCase = true) })
        assertEquals(at("New directory"), disk.make(root.shown, "New directory"))
        assertEquals(FileKind.DIRECTORY, Disk.kind(root.resolve("New directory")))
    }

    @Test
    fun namesEverySystemTakes() {
        assertNull(disk.refuses("Birch 2.plant"))
        for (bad in listOf("", "..", "a:b", "a|b", "a?", "end.", "end ", "CON", "com1.txt", "tab\tname")) assertNotNull(disk.refuses(bad), bad)
    }

    @Test
    fun aTypedPathIsReadFromTheDirectoryOpen() {
        assertEquals(at("plants"), disk.resolve(root.shown, "plants"))
        assertEquals(root.shown, disk.resolve(at("plants"), root.shown))
        assertEquals(root.shown, disk.parent(at("plants")))
        assertEquals("plants", disk.name(at("plants")))
        assertNull(disk.resolve(root.shown, " "))
    }

    @Test
    fun aPathPastedIsAWholeOne() {
        assertEquals(root, PickerDisk.pathOf("\"${root.shown}\""))
        assertEquals(userHome()?.resolve("Games"), PickerDisk.pathOf("~/Games"))
        assertNull(PickerDisk.pathOf("plants"))
        assertNull(PickerDisk.pathOf("${root.shown}\n${root.shown}"))
    }

    @Test
    fun itStartsAtAFilesDirectoryOrHome() {
        assertEquals(root, PickerDisk.startDirectory(root.resolve("Birch.plant")))
        assertEquals(root.resolve("plants"), PickerDisk.startDirectory(root.resolve("plants")))
        PickerDisk.last = null
        assertEquals(userHome()?.let(Disk::absolute), PickerDisk.startDirectory(root.resolve("gone/away")))
        val plants = root.resolve("plants")
        assertEquals(plants, PickerDisk.startDirectory(root.resolve("elsewhere/far"), plants), "kept within it")
        assertEquals(plants, PickerDisk.startDirectory(plants.resolve("ash.plant"), plants))
    }

    @Test
    fun keptWithinADirectoryItIsCalledAsTheProgramCallsIt() {
        val plants = PickerDisk(within = FilePlace("Greenhouse", root.resolve("plants")), io = Dispatchers.Unconfined)
        assertEquals("Greenhouse", plants.name(at("plants")))
        val browser = FileBrowser(plants, at("plants"), within = at("plants"))
        browser.go(root.shown)
        assertEquals(at("plants"), browser.directory)
    }

    @Test
    fun theProgramsPlacesStandBetweenHomeAndTheDrives() = runTest {
        val places = PickerDisk(places = { listOf(FilePlace("Sample", root)) }, io = Dispatchers.Unconfined).places()
        val sample = places.single { it.name == "Sample" }
        assertEquals("Project" to root.shown, sample.group to sample.path)
        assertFalse(places.dropWhile { it !== sample }.any { it.group == "Places" })
    }

    @OptIn(ExperimentalTime::class)
    @Test
    fun aDayIsWrittenShort() {
        val now = Clock.System.now().toEpochMilliseconds()
        assertTrue(Regex("Today, \\d\\d:\\d\\d").matches(disk.written(now)), disk.written(now))
        assertTrue(Regex("\\d{1,2} [A-Z][a-z]{2} 2001").matches(disk.written(1_000_000_000_000)), disk.written(1_000_000_000_000))
    }
}
