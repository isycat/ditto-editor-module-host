package toolkit.appshell.jobs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.concurrent.thread
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import toolkit.files.filePath
import toolkit.ui.EditorTheme
import toolkit.ui.Label

/**
 * The jobs list (F14): a job reports its progress, Cancel stops it and leaves nothing it began, one that finishes puts
 * what it made in place whole, and one that fails says why. Fake jobs, stepped by hand: no clock is waited on.
 */
@OptIn(ExperimentalTestApi::class)
class JobsTest {
    private val directory: Path = Files.createTempDirectory("jobs")

    /** A job that makes [into] in a staged directory: half of it, then waits on [gate], then the rest. */
    private suspend fun JobContext.makeHalfThenWait(into: Path, gate: CompletableDeferred<Unit>, halfway: CompletableDeferred<Unit>): JobResult {
        val staged = stage(into)
        Files.writeString(staged.resolve("first.txt"), "first")
        progress(0.5f, "Writing the second half")
        halfway.complete(Unit)
        gate.await()
        Files.writeString(staged.resolve("second.txt"), "second")
        return JobResult("Made ${into.name}", output = into.filePath)
    }

    /** The program's list is made by whoever asks for it first, as a compile starting while the window's first frame composes. */
    @Test
    fun aListAnotherThreadMakesDuringACompositionIsReadInIt() {
        val composition = Snapshot.takeMutableSnapshot()
        try {
            lateinit var jobs: Jobs
            thread { jobs = Jobs() }.join()
            assertEquals(emptyList(), composition.enter { jobs.all })
        } finally {
            composition.dispose()
        }
    }

    @Test
    fun aFinishedJobPutsWhatItMadeInPlaceWholeAndACancelledOneLeavesNothing() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val jobs = Jobs(shownAfter = 0)
        val done = directory.resolve("done")
        Files.createDirectories(done)
        Files.writeString(done.resolve("old.txt"), "what was there")
        val gate = CompletableDeferred(Unit)
        val finished = jobs.start("Make", "done", scope) { makeHalfThenWait(done, gate, CompletableDeferred()) }
        withTimeout(10_000) { finished.coroutine!!.join() }
        assertEquals(JobState.DONE, finished.state)
        assertEquals("second", done.resolve("second.txt").readText())
        assertFalse(done.resolve("old.txt").exists(), "what was there is replaced whole")

        val cancelled = directory.resolve("cancelled")
        val halfway = CompletableDeferred<Unit>()
        val stuck = CompletableDeferred<Unit>()
        val job = jobs.start("Make", "cancelled", scope, JobSource.AGENT) { makeHalfThenWait(cancelled, stuck, halfway) }
        withTimeout(10_000) { halfway.await() }
        job.cancel()
        stuck.complete(Unit)
        withTimeout(10_000) { job.coroutine!!.join() }
        assertEquals(JobState.CANCELLED, job.state)
        assertFalse(cancelled.exists(), "nothing half-made is at the destination")
        assertEquals(listOf("done"), directory.listDirectoryEntries().map { it.name }, "no staged directory is left beside it")
        assertEquals(2, jobs.all.size, "ended jobs stay until dismissed")
        jobs.dismissEnded()
        assertEquals(emptyList(), jobs.all)
        scope.cancel()
    }

    @Test
    fun whatAJobMakesIntoADirectoryTakesOnlyItsOwnPlaces() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val jobs = Jobs(shownAfter = 0)
        val builds = directory.resolve("builds")
        Files.createDirectories(builds.resolve("other-game"))
        Files.createDirectories(builds.resolve("game"))
        Files.writeString(builds.resolve("game").resolve("old.txt"), "the last build")
        val made = jobs.start("Export", "game", scope) {
            val into = stageInto(builds)
            Files.createDirectories(into.resolve("game"))
            Files.writeString(into.resolve("game").resolve("new.txt"), "this build")
            Files.writeString(into.resolve("game.tar.gz"), "packed")
            null
        }
        withTimeout(10_000) { made.coroutine!!.join() }
        assertEquals(JobState.DONE, made.state)
        assertEquals(listOf("game", "game.tar.gz", "other-game"), builds.listDirectoryEntries().map { it.name }.sorted())
        assertEquals(listOf("new.txt"), builds.resolve("game").listDirectoryEntries().map { it.name })

        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val cancelled = jobs.start("Export", "game", scope) {
            Files.writeString(stageInto(builds).resolve("game.tar.gz"), "half")
            started.complete(Unit)
            gate.await()
            null
        }
        withTimeout(10_000) { started.await() }
        cancelled.cancel()
        withTimeout(10_000) { cancelled.coroutine!!.join() }
        assertEquals(JobState.CANCELLED, cancelled.state)
        assertEquals(listOf("game", "game.tar.gz", "other-game"), builds.listDirectoryEntries().map { it.name }.sorted())
        assertEquals("packed", builds.resolve("game.tar.gz").readText())
        scope.cancel()
    }

    @Test
    fun whatAStoppedProgramLeftAsideIsSweptAndARunningJobsIsNot() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val jobs = Jobs(shownAfter = 0)
        val builds = directory.resolve("swept")
        // A program stopped mid-export left its half-made build aside.
        Files.createDirectories(builds.resolve(".job-123/made/game"))
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Path>()
        val running = jobs.start("Export", "game", scope) {
            started.complete(stageInto(builds))
            gate.await()
            null
        }
        val stage = withTimeout(10_000) { started.await() }
        assertEquals(listOf(stage.parent.name), builds.listDirectoryEntries().map { it.name }, "the stale one is gone")
        // A second job staging beside it leaves the running one's alone.
        val second = jobs.start("Export", "other", scope) { stageInto(builds); null }
        withTimeout(10_000) { second.coroutine!!.join() }
        assertTrue(stage.exists(), "a running job's directory is kept")
        running.cancel()
        assertTrue(running.cancelling || running.state == JobState.CANCELLED)
        withTimeout(10_000) { running.coroutine!!.join() }
        assertFalse(running.cancelling)
        assertEquals(emptyList(), builds.listDirectoryEntries())
        scope.cancel()
    }

    /** On Windows a read-only file is not deleted as it is (from Java 25 on not by File.delete either). */
    @Test
    fun readOnlyFilesAJobMadeOrReplacedGoWithItsDirectory() {
        val builds = directory.resolve("read-only")
        fun readOnly(at: java.nio.file.Path) {
            Files.createDirectories(at.parent)
            Files.writeString(at, "read-only")
            assertTrue(at.toFile().setReadOnly())
        }
        // One a stopped program left is swept as the next begins, and a failed one removes its own.
        readOnly(builds.resolve(".job-123/made/game/.git/objects/1a"))
        runCatching { staged { readOnly(stageInto(builds).resolve("game/.git/objects/2b")); error("cancelled") } }
        assertEquals(emptyList(), builds.listDirectoryEntries().map { it.name })
        // What it replaces goes as it ends well, and what it made stays as it made it.
        readOnly(builds.resolve("game/old.txt"))
        staged { readOnly(stageInto(builds).resolve("game/new.txt")) }
        assertEquals(listOf("game"), builds.listDirectoryEntries().map { it.name })
        assertEquals(listOf("new.txt"), builds.resolve("game").listDirectoryEntries().map { it.name })
        assertFalse(Files.isWritable(builds.resolve("game/new.txt")) && System.getProperty("os.name").startsWith("Windows"))
        builds.resolve("game/new.txt").toFile().setWritable(true)
    }

    @Test
    fun whatALinkInAJobsDirectoryLeadsToStays() {
        val builds = directory.resolve("linked")
        val kept = Files.createDirectories(directory.resolve("kept")).resolve("asset.txt")
        Files.writeString(kept, "kept")
        runCatching {
            staged {
                // Windows lets only some accounts make links: there the test has nothing to say.
                runCatching { Files.createSymbolicLink(stageInto(builds).resolve("assets"), kept.parent) }
                error("cancelled")
            }
        }
        assertEquals(emptyList(), builds.listDirectoryEntries())
        assertTrue(kept.exists(), "what the link led to")
    }

    @Test
    fun aJobThatEndsWellInAMomentNeverShowsAndANewRunTakesItsRow() = kotlinx.coroutines.test.runTest {
        // On the test's clock: no time is waited.
        val jobs = Jobs(background = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler))
        val quick = jobs.start("Compile", "game code", this) { kotlinx.coroutines.delay(500); null }
        quick.awaitEnd()
        assertEquals(JobState.DONE, quick.state)
        assertEquals(emptyList(), jobs.all, "half a second: never shown")
        val slow = jobs.start("Compile", "game code", this) { kotlinx.coroutines.delay(1500); null }
        kotlinx.coroutines.delay(1100)
        assertEquals(listOf(slow), jobs.running, "shown once it has run a second")
        slow.awaitEnd()
        assertEquals(listOf(slow), jobs.all, "ended, it stays until dismissed")
        val again = jobs.start("Compile", "game code", this) { error("an error on line 3") }
        again.awaitEnd()
        assertEquals(listOf(again), jobs.all, "the newest run takes the row; a failure shows however quick")
    }

    @Test
    fun whatAJobDidInPlaceIsUndoneWhenItIsStoppedAndStopWaitsForThat() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val jobs = Jobs(shownAfter = 0)
        val imported = java.util.Collections.synchronizedList(ArrayList<String>())
        val second = CompletableDeferred<Unit>()
        val job = jobs.start("Import", "2 files into Assets", scope) {
            imported += "rock.png"
            onUndo { imported -= "rock.png" }
            second.complete(Unit)
            CompletableDeferred<Unit>().await()
            null
        }
        runBlocking { withTimeout(10_000) { second.await() } }
        // As a project closing: its jobs stop, and it goes on only once they have undone what they did.
        jobs.stop(scope)
        assertEquals(emptyList(), imported.toList(), "the file it brought in is gone again")
        runBlocking { withTimeout(10_000) { job.awaitEnd() } }
        assertEquals(JobState.CANCELLED, job.state)
    }

    @Test
    fun aJobOnAThreadOfItsOwnIsFollowedAndCancelReachesItsOwner() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val jobs = Jobs(shownAfter = 0)
        val built = jobs.track("Compile", "the game code", scope) {}
        withTimeout(10_000) { while (built.job == null) kotlinx.coroutines.yield() }
        built.done(JobResult("Built in 1200 ms"))
        withTimeout(10_000) { built.job!!.awaitEnd() }
        assertEquals(JobState.DONE, built.job!!.state)

        var told = 0
        val stopped = jobs.track("Compile", "the game code", scope) { told++ }
        withTimeout(10_000) { while (stopped.job == null) kotlinx.coroutines.yield() }
        stopped.job!!.cancel()
        assertTrue(stopped.stopping, "stopping as soon as Cancel is pressed")
        withTimeout(10_000) { stopped.job!!.awaitEnd() }
        assertEquals(1, told, "its owner is told once")
        assertTrue(stopped.cancelled)
        assertEquals(JobState.CANCELLED, stopped.job!!.state)
        assertEquals(listOf(stopped.job), jobs.all, "the new run took the old one's row")
        scope.cancel()
    }

    /** An export as the program's notice: under way it can be cancelled, failed it can be run again. */
    @Test
    fun aJobsNoticeSaysHowItGoes() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val gate = CompletableDeferred<Unit>()
        val going = CompletableDeferred<Unit>()
        val job = Jobs(shownAfter = 0).start("Export", "gear", scope) {
            progress(0.5f, "Writing gear.step")
            going.complete(Unit)
            gate.await()
            error("the disk is full")
        }
        withTimeout(10_000) { going.await() }
        var again = 0
        val notice = JobNotice(job) { again++ }
        assertEquals(listOf("Export gear", "Writing gear.step", 0.5f, listOf("Cancel")), listOf(notice.text, notice.about, notice.progress?.share, notice.actions.map { it.text }))
        gate.complete(Unit)
        withTimeout(10_000) { job.awaitEnd() }
        assertEquals(listOf("Export did not finish", "the disk is full", null, false), listOf(notice.text, notice.about, notice.progress, notice.goes))
        notice.actions.single().onClick()
        assertEquals(1, again)
        scope.cancel()
    }

    @Test
    fun aFailedJobSaysWhy() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val jobs = Jobs(shownAfter = 0)
        val job = jobs.start("Bake", "terrain", scope) {
            stage(directory.resolve("baked"))
            throw IllegalStateException("the height map is missing")
        }
        withTimeout(10_000) { job.coroutine!!.join() }
        assertEquals(JobState.FAILED, job.state)
        assertEquals("the height map is missing", job.result?.summary)
        assertEquals(emptyList(), directory.listDirectoryEntries())
        scope.cancel()
    }

    @Test
    fun theListShowsAJobsProgressAndCancelStopsIt() = runComposeUiTest {
        val jobs = Jobs(shownAfter = 0)
        val into = directory.resolve("Export")
        val halfway = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        lateinit var job: Job
        setContent {
            val scope = rememberCoroutineScope()
            androidx.compose.runtime.LaunchedEffect(Unit) {
                job = jobs.start("Export", "witchy-showcase for Windows", scope) { makeHalfThenWait(into, gate, halfway) }
            }
            EditorTheme { JobsSign(jobs) }
        }
        waitUntil(timeoutMillis = 10_000) { halfway.isCompleted }
        java.awt.EventQueue.invokeAndWait {}
        onNodeWithTag(JOBS_SIGN_TAG).performClick()
        waitForIdle()
        onAllNodesWithText("Export witchy-showcase for Windows").assertCountEquals(2)
        onNodeWithText("Writing the second half", substring = true).assertExists()
        onNodeWithText("50%").assertExists()
        pictures?.let { save(it.resolve("jobs-running.png")) }
        onNodeWithContentDescription("Stop").performClick()
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { job.state == JobState.CANCELLED }
        waitForIdle()
        onNodeWithText("Cancelled; nothing it began is left").assertExists()
        assertFalse(into.exists())
        assertTrue(directory.listDirectoryEntries().isEmpty(), "${directory.listDirectoryEntries()}")
        pictures?.let { save(it.resolve("jobs-cancelled.png")) }
    }

    @Test
    fun timesReadAsMinutesAndSeconds() {
        assertEquals("4 s", duration(4_200))
        assertEquals("2 min 05 s", duration(125_000))
        assertEquals("1 h 03 min", duration(3_780_000))
    }

    /** Where the pictures this test makes are kept for a person to look at: `-Ptoolkit.jobs.pictures=<dir>`. */
    private val pictures = System.getProperty("toolkit.jobs.pictures")?.let { Path.of(it).also(Files::createDirectories) }

    private fun androidx.compose.ui.test.ComposeUiTest.save(file: Path) {
        val roots = onAllNodes(androidx.compose.ui.test.isRoot())
        val image = roots[roots.fetchSemanticsNodes().size - 1].captureToImage()
        val skia = org.jetbrains.skia.Image.makeFromBitmap(image.asSkiaBitmap())
        Files.write(file, skia.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
    }

    /**
     * Said from the work's thread in the middle of the composition that first shows it, just before that reads it
     * (EDITOR-32). In a row of the test's own: [JobsList]'s is composed again each second, with its clock.
     */
    @Test
    fun whatAJobSaysAsItIsFirstShownIsShown() = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val jobs = Jobs(shownAfter = 0)
        val say = CompletableDeferred<Unit>()
        val said = CompletableDeferred<Unit>()
        val job = jobs.start("Bake", "terrain", scope) {
            say.await()
            progress(0.42f, "Baking the light")
            said.complete(Unit)
            awaitCancellation()
        }
        var shows by mutableStateOf(false)
        setContent {
            EditorTheme {
                if (shows) {
                    remember {
                        say.complete(Unit)
                        runBlocking { withTimeout(10_000) { said.await() } }
                    }
                    Label("${job.step}: ${job.progress}")
                }
            }
        }
        waitForIdle()
        shows = true
        waitForIdle()
        onNodeWithText("Baking the light: 0.42").assertExists()
        assertEquals(listOf("Baking the light"), job.log.toList())
        scope.cancel()
    }
}
