package toolkit.appshell

import toolkit.shell.FileOpener
import toolkit.shell.FileType
import toolkit.shell.Associations

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The editor's offer to open project files: made only where its launcher does not open them, never once turned off, and
 * "Don't ask again" kept in the preferences whichever way it is answered. A stand-in for the system answers, so the
 * person's own computer is never changed by a test.
 */
class FileTypesOfferTest {
    private val scratch: Path = Files.createTempDirectory("moonshine-file-types")
    private val launcher = Path.of("C:\\moonshine\\moonshine.exe")

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    private class StandIn(var opens: Boolean = false, val fails: Boolean = false) : Associations {
        var looked = 0
        var taken = 0
        override fun associated(app: FileOpener, launcher: Path) = opens.also { looked++ }
        override fun associate(app: FileOpener, launcher: Path): List<String> {
            if (fails) error("access denied")
            taken++
            opens = true
            return listOf("Set it")
        }
    }

    /** The person's choice, as a program keeps it between its starts. */
    private val choice = object : FileTypesChoice {
        override var offerFileTypes = true
    }

    private fun settings() = choice

    private val editorFiles = object : FileOpener {
        override val id = "editor"
        override val name = "moonshine"
        override val fileTypes = listOf(FileType("moonshine", "moonshine project", "application/x-moonshine-project", "cat.isy.moonshine.project"))
    }

    @Test
    fun asksWhereTheLauncherDoesNotOpenThemAndTakesThemOnYes() = runBlocking {
        val system = StandIn()
        val offer = FileTypesOffer(settings(), system, launcher, editorFiles)
        offer.look()
        assertTrue(offer.asking)
        assertEquals(listOf("Set it"), offer.accept())
        assertFalse(offer.asking)
        assertEquals(1, system.taken)
        assertTrue(settings().offerFileTypes, "yes without don't ask again leaves the offer on, for a launcher that moves")

        val again = FileTypesOffer(settings(), system, launcher, editorFiles)
        again.look()
        assertFalse(again.asking, "opened by this launcher already: no question")
    }

    @Test
    fun dontAskAgainIsKeptOnEitherAnswer() = runBlocking {
        for (yes in listOf(false, true)) {
            choice.offerFileTypes = true
            val system = StandIn()
            val offer = FileTypesOffer(settings(), system, launcher, editorFiles)
            offer.look()
            offer.dontAskAgain = true
            if (yes) offer.accept() else offer.decline()
            assertFalse(offer.asking)
            assertFalse(settings().offerFileTypes, "kept in the preferences (yes: $yes)")
            system.opens = false
            val next = FileTypesOffer(settings(), system, launcher, editorFiles)
            next.look()
            assertFalse(next.asking)
        }
    }

    @Test
    fun notNowAsksAgainNextStart() = runBlocking {
        val system = StandIn()
        FileTypesOffer(settings(), system, launcher, editorFiles).apply { look(); decline() }
        val next = FileTypesOffer(settings(), system, launcher, editorFiles)
        next.look()
        assertTrue(next.asking)
    }

    @Test
    fun neverAsksWithoutALauncherOrASystemToAskOrOnceTurnedOff() = runBlocking {
        val system = StandIn()
        FileTypesOffer(settings(), system, null, editorFiles).apply { look(); assertFalse(asking, "run from a build, with no launcher of its own") }
        FileTypesOffer(settings(), null, launcher, editorFiles).apply { look(); assertFalse(asking, "macOS") }
        settings().offerFileTypes = false
        FileTypesOffer(settings(), system, launcher, editorFiles).apply { look(); assertFalse(asking, "turned off in the preferences") }
        assertEquals(0, system.looked, "nothing asked of the system")
    }

    @Test
    fun aFailureSaysWhyAndChangesNoPreference() = runBlocking {
        val offer = FileTypesOffer(settings(), StandIn(fails = true), launcher, editorFiles)
        offer.look()
        offer.dontAskAgain = true
        assertTrue(offer.accept().isEmpty())
        assertNotNull(offer.failure).let { assertTrue("access denied" in it, it) }
        assertTrue(offer.asking, "the bar stays to say so")
        assertTrue(settings().offerFileTypes)
        offer.decline()
        assertNull(offer.failure)
    }

    @Test
    fun anAppsOfferNamesItAndEachOfItsFilesAndTakesThemForIt() = runBlocking {
        val plants = object : FileOpener {
            override val id = "plants"
            override val name = "moonshine plants"
            override val fileTypes = listOf(
                toolkit.shell.FileType("msplant", "moonshine plant", "application/x-moonshine-plant", "cat.isy.moonshine.plant"),
                toolkit.shell.FileType("plant", "moonshine plant", "application/x-moonshine-plant", "cat.isy.moonshine.plant.project"),
                toolkit.shell.FileType("plantpart", "moonshine plant part", "application/x-moonshine-plant-part", "cat.isy.moonshine.plantpart"),
            )
        }
        var asked: FileOpener? = null
        val system = object : Associations {
            override fun associated(app: FileOpener, launcher: Path) = false
            override fun associate(app: FileOpener, launcher: Path) = listOf("Set it").also { asked = app }
        }
        val offer = FileTypesOffer(settings(), system, launcher, plants)
        assertEquals("Make moonshine plants open .msplant, .plant and .plantpart files when you double-click them?", offer.question)
        assertEquals("Open them with moonshine plants", offer.answer)
        offer.look()
        assertTrue(offer.asking)
        offer.accept()
        assertEquals(plants, asked, "the app's own files are taken, for the app")
        assertEquals("Make moonshine open .moonshine files when you double-click them?", FileTypesOffer(settings(), system, launcher, editorFiles).question)
        val code = object : FileOpener {
            override val id = "ide"
            override val name = "moonshine IDE"
            override val fileTypes = listOf("kt", "kts", "slang", "md", "json").map { FileType(it, it, "text/plain", "public.plain-text", declares = false) }
            override val takesDefault = false
        }
        FileTypesOffer(settings(), system, launcher, code).let {
            assertEquals("List moonshine IDE under Open with for .kt, .kts, .slang and 2 more files?", it.question, "it asks to be offered, not to take the files")
            assertEquals("List it", it.answer)
        }
        val none = object : FileOpener { override val id = "none"; override val name = "none"; override val fileTypes = emptyList<toolkit.shell.FileType>() }
        FileTypesOffer(settings(), system, launcher, none).also { it.look() }.let { assertFalse(it.asking, "an app with no files of its own asks nothing") }
    }
}