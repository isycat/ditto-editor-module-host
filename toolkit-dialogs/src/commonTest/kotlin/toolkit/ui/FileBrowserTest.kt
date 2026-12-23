package toolkit.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.shown
import toolkit.files.userHome
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The file picker's browsing, apart from its drawing: a directory's rows, directories first in natural order, filtered by the
 * patterns, the search and hidden files; choosing one or several with the mouse and keys; opening directories, going back,
 * forward and up; and a typed path.
 */
class FileBrowserTest {
    private val root: FilePath = Disk.temporaryDirectory("sample-file-browser")

    init {
        Disk.makeDirectories(root.resolve("plants"))
        Disk.makeDirectories(root.resolve("textures"))
        Disk.makeDirectories(root.resolve(".git"))
        for (name in listOf("plant 10.plant", "plant 2.plant", "Birch.plant", "notes.txt", "bark.PNG")) write(name, name)
        write("plants/ash.plant", "ash")
    }

    @AfterTest
    fun cleanUp() {
        delete(root)
    }

    private fun delete(path: FilePath) {
        if (Disk.kind(path) == FileKind.DIRECTORY) Disk.entries(path).forEach { delete(it.path) }
        Disk.delete(path)
    }

    private fun write(name: String, text: String) = Disk.write(root.resolve(name), text.encodeToByteArray())

    private fun browser(patterns: List<String> = listOf("*.plant"), multiple: Boolean = false, at: FilePath = root) =
        FileBrowser(at, patterns, multiple).also { runBlocking { it.load(Dispatchers.Unconfined) } }

    private val FileBrowser.names get() = shown.map { it.name }

    @Test
    fun directoriesComeFirstThenFilesInNaturalOrderMatchingThePatterns() {
        val browser = browser()
        assertEquals(listOf("plants", "textures", "Birch.plant", "plant 2.plant", "plant 10.plant"), browser.names)
        browser.allFiles = true
        assertEquals(listOf("plants", "textures", "bark.PNG", "Birch.plant", "notes.txt", "plant 2.plant", "plant 10.plant"), browser.names)
    }

    @Test
    fun patternsMatchAnyCase() {
        val browser = browser(listOf("*.png"))
        assertEquals(listOf("plants", "textures", "bark.PNG"), browser.names)
    }

    @Test
    fun hiddenRowsShowOnlyWhenAsked() {
        val browser = browser()
        assertFalse(".git" in browser.names)
        browser.showHidden = true
        assertTrue(".git" in browser.names)
    }

    @Test
    fun theSearchFiltersByNameAnyCase() {
        val browser = browser()
        browser.search("PLANT")
        assertEquals(listOf("plants", "Birch.plant", "plant 2.plant", "plant 10.plant"), browser.names)
        // The first match is chosen as it shows, for Enter to take.
        assertEquals(0, browser.cursor)
        browser.search("bir")
        assertEquals(listOf(root.resolve("Birch.plant")), browser.chosenFiles)
        browser.search("nothing")
        assertEquals(emptyList(), browser.names)
        assertEquals(-1, browser.cursor)
    }

    @Test
    fun sortingByAColumnTwiceReversesIt() {
        val browser = browser()
        browser.sortBy(FileSort.NAME)
        assertEquals(listOf("textures", "plants", "plant 10.plant", "plant 2.plant", "Birch.plant"), browser.names)
        browser.sortBy(FileSort.SIZE)
        // The largest first, directories still before files, by name.
        assertEquals(listOf("plants", "textures", "plant 10.plant", "plant 2.plant", "Birch.plant"), browser.names)
    }

    @Test
    fun aClickSelectsOneRowAndTheKeysMoveIt() {
        val browser = browser()
        browser.click(2)
        assertEquals(listOf(root.resolve("Birch.plant")), browser.chosenFiles)
        browser.move(1)
        assertEquals(listOf(root.resolve("plant 2.plant")), browser.chosenFiles)
        // Ctrl and Shift choose only one where only one can be chosen.
        browser.click(4, ctrl = true)
        assertEquals(listOf(root.resolve("plant 10.plant")), browser.chosenFiles)
    }

    @Test
    fun ctrlAndShiftChooseSeveralWhereSeveralCanBe() {
        val browser = browser(multiple = true)
        browser.click(2)
        browser.click(4, shift = true)
        assertEquals(listOf("Birch.plant", "plant 2.plant", "plant 10.plant"), browser.chosenFiles.map { it.name })
        browser.click(3, ctrl = true)
        assertEquals(listOf("Birch.plant", "plant 10.plant"), browser.chosenFiles.map { it.name })
        browser.selectAll()
        assertEquals(3, browser.chosenFiles.size)
    }

    @Test
    fun theRowChosenStaysChosenAsTheOrderChanges() {
        val browser = browser()
        browser.click(2)
        browser.sortBy(FileSort.NAME)
        assertEquals("Birch.plant", browser.shown[browser.cursor].name)
        assertEquals(listOf(root.resolve("Birch.plant")), browser.activate(browser.cursor))
    }

    @Test
    fun aDirectorySelectedIsNeverAFileChosen() {
        val browser = browser()
        browser.click(0)
        assertEquals(emptyList(), browser.chosenFiles)
    }

    @Test
    fun openingADirectoryGoesInAndBackForwardAndUpReturn() = runTest {
        val browser = browser()
        assertNull(browser.activate(0))
        assertEquals(root.resolve("plants"), browser.dir)
        browser.load(Dispatchers.Unconfined)
        assertEquals(listOf("ash.plant"), browser.names)
        assertEquals(listOf(root.resolve("plants/ash.plant")), browser.activate(0))

        browser.goBack()
        assertEquals(root, browser.dir)
        assertTrue(browser.canGoForward)
        browser.goForward()
        assertEquals(root.resolve("plants"), browser.dir)

        browser.goUp()
        browser.load(Dispatchers.Unconfined)
        assertEquals(root, browser.dir)
        // Up lands on the directory it came from.
        assertEquals("plants", browser.shown[browser.cursor].name)
    }

    @Test
    fun aTypedPathOpensADirectoryOrChoosesAFile() = runTest {
        val browser = browser()
        assertNull(browser.typed("plants", Dispatchers.Unconfined))
        assertEquals(root.resolve("plants"), browser.dir)
        assertEquals(listOf(root.resolve("Birch.plant")), browser.typed("\"${root.resolve("Birch.plant").shown}\"", Dispatchers.Unconfined))
        assertNull(browser.typed("missing", Dispatchers.Unconfined))
        assertTrue(browser.problem.orEmpty().startsWith("There is no directory or file at"))
    }

    @Test
    fun aDirectoryThatCannotBeReadSaysWhy() = runTest {
        val browser = FileBrowser(root.resolve("gone"), emptyList(), false)
        browser.load(Dispatchers.Unconfined)
        assertTrue(browser.problem.orEmpty().endsWith("it is no longer there"), browser.problem)
        assertEquals(emptyList(), browser.shown)
    }

    @Test
    fun itStartsAtAFileDirectoryOrHome() {
        assertEquals(root, FileBrowser.startDirectory(root.resolve("Birch.plant")))
        assertEquals(root.resolve("plants"), FileBrowser.startDirectory(root.resolve("plants")))
        FileBrowser.lastDirectory = null
        assertEquals(userHome()?.let(Disk::absolute), FileBrowser.startDirectory(root.resolve("gone/away")))
    }

    @Test
    fun keptWithinARootNothingAboveItOpens() = runTest {
        val plants = root.resolve("plants")
        val browser = FileBrowser(FileBrowser.startDirectory(root.resolve("elsewhere/far"), plants), listOf("*.plant"), false, plants)
        assertEquals(plants, browser.dir)
        assertFalse(browser.canGoUp)
        browser.goUp()
        browser.go(root)
        assertEquals(plants, browser.dir)
        assertNull(browser.typed(root.resolve("Birch.plant").shown, Dispatchers.Unconfined))
        assertTrue(browser.problem.orEmpty().endsWith("is outside plants"), browser.problem)
        assertEquals(listOf(plants.resolve("ash.plant")), browser.typed("ash.plant", Dispatchers.Unconfined))
        // A start inside it is kept.
        assertEquals(plants, FileBrowser.startDirectory(plants.resolve("ash.plant"), plants))
        assertEquals(listOf(root.resolve("plants"), root.resolve("textures")), FileBrowser.directories(root))
    }

    @Test
    fun savingNamesTheFileInTheOpenDirectoryWithItsExtension() = runTest {
        val browser = browser()
        val io = Dispatchers.Unconfined
        assertEquals(root.resolve("oak.plant"), browser.saveTarget("oak", io), "the filter's extension added")
        assertEquals(root.resolve("oak.plant"), browser.saveTarget(" oak.plant ", io))
        assertEquals(root.resolve("plants/elm.plant"), browser.saveTarget(root.resolve("plants/elm").shown, io), "a path typed whole")
        browser.allFiles = true
        assertEquals(root.resolve("oak.txt"), browser.saveTarget("oak.txt", io), "all files shown, the name is kept")
        assertNull(browser.saveTarget("plants", io), "a directory typed opens")
        assertEquals(root.resolve("plants"), browser.dir)
        assertNull(browser.saveTarget("a<b", io))
        assertTrue(browser.problem.orEmpty().startsWith("A name can't hold <"), browser.problem)
        assertNull(browser.saveTarget("missing/oak", io))
        assertTrue(browser.problem.orEmpty().startsWith("There is no directory"), browser.problem)
    }

    @Test
    fun namesEverySystemTakes() {
        assertNull(FileBrowser.nameProblem("Birch 2.plant"))
        for (bad in listOf("", "..", "a:b", "a|b", "a?", "end.", "end ", "CON", "com1.txt", "tab\tname")) assertTrue(FileBrowser.nameProblem(bad) != null, bad)
    }

    @Test
    fun renamingAndANewDirectoryKeepTheRowChosen() = runTest {
        val browser = browser()
        val io = Dispatchers.Unconfined
        assertNull(browser.rename(root.resolve("Birch.plant"), "Silver birch.plant", io))
        assertEquals(setOf(root.resolve("Silver birch.plant")), browser.selected)
        assertEquals("plant 2.plant is already there", browser.rename(root.resolve("Silver birch.plant"), "plant 2.plant", io))
        // Only its case changed, it is renamed, also where names ignore case and the new name is the same file.
        assertNull(browser.rename(root.resolve("Silver birch.plant"), "silver birch.plant", io))
        assertEquals(listOf("silver birch.plant"), browser.shown.map { it.name }.filter { it.equals("silver birch.plant", ignoreCase = true) })
        assertEquals(root.resolve("New directory"), browser.newDirectory(io))
        assertEquals(root.resolve("New directory 2"), browser.newDirectory(io))
        assertEquals(setOf(root.resolve("New directory 2")), browser.selected)
    }

    @Test
    fun aDroppedFileOpensItsDirectoryChosenInIt() = runTest {
        val browser = browser()
        val io = Dispatchers.Unconfined
        assertEquals(root.resolve("plants/ash.plant"), browser.reveal(root.resolve("plants/ash.plant"), io))
        assertEquals(root.resolve("plants"), browser.dir)
        browser.load(io)
        assertEquals(setOf(root.resolve("plants/ash.plant")), browser.selected)
        assertNull(browser.reveal(root.resolve("textures"), io), "a directory dropped opens")
        assertEquals(root.resolve("textures"), browser.dir)
    }

    @Test
    fun choosingADirectoryShowsOnlyDirectories() {
        val browser = FileBrowser(root, emptyList(), false, directoriesOnly = true).also { runBlocking { it.load(Dispatchers.Unconfined) } }
        assertEquals(listOf("plants", "textures"), browser.names)
    }

    @Test
    fun namesSortNaturally() {
        val sorted = listOf("b10", "B2", "a", "b1", "b02x").sortedWith(NaturalOrder)
        assertEquals(listOf("a", "b1", "B2", "b02x", "b10"), sorted)
    }
}
