package toolkit.appshell.update

import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.updates.Update
import toolkit.updates.UpdateProblem
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What is asked about a newer version, and what each answer does, a run after a run; what puts it in place is toolkit-updates' own to test. */
class UpdatesTest {
    private val directory = Files.createTempDirectory("updates")
    private val preferences = Preferences(directory)
    private var today = "2026-12-30"

    /** The version released, whether it can be brought in, and the one in the program's place. */
    private var released = "1.4.0"
    private var refused: UpdateProblem? = null
    private var installed = "1.3.0"
    private var checks = 0
    private val started = ArrayList<List<String>>()

    @AfterTest
    fun cleanUp() {
        directory.toFile().deleteRecursively()
    }

    /** The question as a run of the program begins. */
    private fun run() = Updates("1.3.0", preferences, object : Updates.Does {
        override suspend fun check(): Update? {
            checks++
            return if (installed == released) null else Update(released) { told -> told(0.5f); refused.also { if (it == null) installed = released } }
        }

        override fun runsWell() = Unit
        override fun startAnew(arguments: List<String>) = started.add(arguments)
    }, { today })

    @Test
    fun nowBringsItInAndStartsAnew() = runBlocking {
        val updates = run()
        updates.look()
        assertEquals("1.4.0", updates.asking?.version)
        assertEquals("1.3.0", installed, "nothing before the person says so")
        updates.now { updates.startsAnew(listOf(FilePath.of("/a/b.note"))) }
        assertEquals("1.4.0", installed)
        assertNull(updates.asking)
        assertEquals("b.note", FilePath.of(started.single().single()).name)
    }

    @Test
    fun forNextLaunchBringsItInUnseenAndAsksNoMore() = runBlocking {
        run().run { look(); nextLaunch(); assertNull(asking) }
        assertEquals("1.4.0", installed)
        run().run { look(); assertNull(asking) }
    }

    @Test
    fun whatWasForTheNextLaunchAndDidNotArriveIsBroughtInAtTheNextStart() = runBlocking {
        refused = UpdateProblem.OFFLINE
        run().run { look(); nextLaunch(); assertNull(failure, "nobody waits for it") }
        assertEquals("1.3.0", installed)
        refused = null
        run().run { look(); assertNull(asking, "it was answered before") }
        assertEquals("1.4.0", installed)
    }

    @Test
    fun notTodayAsksAgainOnTheNextDate() = runBlocking {
        run().run { look(); notToday(); assertNull(asking) }
        checks = 0
        released = "1.5.0"
        run().run { look(); assertNull(asking, "not for a newer one either") }
        assertEquals(0, checks, "nor is anything read")
        today = "2026-12-31"
        run().run { look(); assertEquals("1.5.0", asking?.version) }
        assertEquals("1.3.0", installed)
    }

    @Test
    fun whyNowFailedIsSaidAndTheNextStartAsksAgain() = runBlocking {
        for (problem in UpdateProblem.entries) {
            refused = problem
            val updates = run()
            updates.look()
            updates.now { error("it does not start anew") }
            assertNotNull(updates.failure)
            assertTrue(!updates.working)
            updates.close()
            assertNull(updates.asking)
            assertNull(updates.failure)
        }
        run().run { look(); assertEquals("1.4.0", asking?.version) }
    }

    @Test
    fun theDateIsAsPeopleWriteItForMachines() {
        assertTrue(Regex("20[0-9]{2}-[01][0-9]-[0-3][0-9]").matches(dateToday()), dateToday())
    }
}
