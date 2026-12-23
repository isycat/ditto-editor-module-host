package toolkit.appshell.jobs

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Output made aside without a job ([staged]) comes into place as a job's does: whole as the work ends well, else not at all. */
class StagedTest {
    private lateinit var builds: Path

    @BeforeTest
    fun theLastBuild() {
        builds = Files.createTempDirectory("toolkit-staged")
        Files.createDirectory(builds.resolve("game")).resolve("old.txt").writeText("the last build")
        builds.resolve("other.txt").writeText("another's")
    }

    @AfterTest
    fun remove() {
        builds.toFile().deleteRecursively()
    }

    private fun names(directory: Path) = directory.listDirectoryEntries().map { it.name }.sorted()

    private fun untouched() {
        assertEquals(listOf("game", "other.txt"), names(builds), "nothing half-made, and nothing left aside")
        assertEquals("the last build", builds.resolve("game/old.txt").readText())
    }

    @Test
    fun whatWorkMakesTakesItsPlacesAsItEnds() {
        val said = staged {
            val into = stageInto(builds)
            Files.createDirectory(into.resolve("game")).resolve("new.txt").writeText("this build")
            into.resolve("game.tar.gz").writeText("packed")
            stage(builds.resolve("notes")).resolve("read.txt").writeText("read me")
            assertFalse(builds.resolve("game.tar.gz").exists(), "aside until the work ends")
            "made"
        }
        assertEquals("made", said)
        assertEquals(listOf("game", "game.tar.gz", "notes", "other.txt"), names(builds))
        assertEquals(listOf("new.txt"), names(builds.resolve("game")), "what was there is replaced whole")
        assertEquals("read me", builds.resolve("notes/read.txt").readText())
    }

    @Test
    fun workThatFailsLeavesWhatWasThere() {
        val failure = assertFailsWith<IllegalStateException> {
            staged {
                Files.createDirectory(stageInto(builds).resolve("game"))
                error("an error on line 3")
            }
        }
        assertEquals("an error on line 3", failure.message)
        untouched()
    }

    @Test
    fun workThatIsCancelledLeavesWhatWasThere() = runBlocking {
        val halfway = CompletableDeferred<Unit>()
        val making = async(Dispatchers.Default) {
            staged {
                Files.createDirectory(stageInto(builds).resolve("game"))
                halfway.complete(Unit)
                awaitCancellation()
            }
        }
        halfway.await()
        making.cancelAndJoin()
        untouched()
    }

    @Test
    fun outputThatCannotTakeItsPlaceLeavesWhatWasThere() {
        assertFailsWith<Exception> {
            staged {
                val into = stageInto(builds)
                Files.createDirectory(into.resolve("game"))
                // Its place is in a directory that went meanwhile.
                val gone = builds.resolve("gone")
                stage(gone.resolve("notes"))
                Files.move(gone, builds.resolve("moved"))
            }
        }
        builds.resolve("moved").toFile().deleteRecursively()
        builds.resolve("gone").toFile().deleteRecursively()
        untouched()
    }

    @Test
    fun workMayReturnToTheCallersCaller() {
        fun make(): Boolean {
            staged {
                stageInto(builds).resolve("new.txt").writeText("new")
                return true
            }
        }
        make()
        assertEquals("new", builds.resolve("new.txt").readText())
    }
}
