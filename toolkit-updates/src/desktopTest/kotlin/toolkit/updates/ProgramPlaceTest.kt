package toolkit.updates

import kotlinx.coroutines.runBlocking
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.Sha256
import toolkit.files.hexOf
import toolkit.shell.ChildProcess
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * A new version downloaded, tried and put in a program's place, and the one before it put back, on each system as it is:
 * the program is a script that answers its trial as [Updater.start] does, in a Mac's bundle one signed ad hoc.
 */
class ProgramPlaceTest {
    private val directory = Disk.temporaryDirectory("updates")
    private val windows = updateSystemName.startsWith("windows")
    private val mac = updateSystemName.startsWith("macos")
    private val program = directory.resolve(if (windows) "notes.cmd" else "notes")
    private val new = Version.of("1.4.0")!!

    @AfterTest
    fun cleanUp() = remove(directory)

    private fun remove(path: FilePath) {
        if (Disk.kind(path) == FileKind.DIRECTORY) for (inside in Disk.entries(path)) remove(inside.path)
        Disk.delete(path)
    }

    private fun script(says: String, more: String = ""): ByteArray =
        (if (windows) "@(echo $says)>\"%TOOLKIT_UPDATE_TRIAL%\"\r\n@rem $more\r\n" else "#!/bin/sh\nprintf '%s' '$says' > \"\$TOOLKIT_UPDATE_TRIAL\"\n# $more\n").encodeToByteArray()

    private fun put(file: FilePath, bytes: ByteArray) {
        Disk.write(file, bytes)
        makeRunnable(file)
    }

    private fun released(bytes: ByteArray, sha: String = hexOf(Sha256().also { it.update(bytes) }.digest())) = ReleaseFile(new, "release-1.4.0", "notes", bytes.size.toLong(), sha)

    /** Updates that read [bytes] from the web, a kilobyte at a time, as [answers] lets each part through. */
    private fun updates(bytes: ByteArray, program: FilePath = this.program, answers: (Long, ByteArray) -> ByteArray? = { _, part -> part }) = ProgramPlace(
        program, trialTakes = 20.seconds, piece = 1000, pauses = listOf(0, 0, 0),
        whole = { null }, part = { _, from, length -> answers(from, bytes.copyOfRange(from.toInt(), from.toInt() + length)) },
    )

    private val beside get() = Disk.entries(directory).map { it.path.name }.toSet()

    @Test
    fun aNewVersionTakesTheProgramsPlaceAndTheOneBeforeIsKeptUntilItRan() = runBlocking {
        val old = script("notes 1.3.0")
        put(program, old)
        val bytes = script("notes 1.4.0", "x".repeat(5000))
        val updates = updates(bytes)
        assertTrue(updates.writable())
        val shares = ArrayList<Float>()
        val downloaded = updates.download("", released(bytes)) { shares += it }
        assertEquals(shares.sorted(), shares)
        assertEquals(1f, shares.last())
        val before = updates.install(downloaded, "notes", new)
        assertTrue(bytes.contentEquals(Disk.read(program)), "the new version is in its place")
        assertTrue(old.contentEquals(Disk.read(directory.resolve(before))), "the one before it is kept")
        assertEquals(setOf(program.name, before), beside)
        assertTrue(updates.holds(released(bytes)))
        updates.tidy()
        assertEquals(setOf(program.name), beside)
    }

    @Test
    fun theVersionBeforeGoesBackInItsPlace() = runBlocking {
        val old = script("notes 1.3.0")
        put(program, old)
        val bytes = script("notes 1.4.0")
        val updates = updates(bytes)
        val before = updates.install(updates.download("", released(bytes)) {}, "notes", new)
        updates.goBack(before)
        assertTrue(old.contentEquals(Disk.read(program)))
        updates.tidy()
        assertEquals(setOf(program.name), beside)
        assertFailsWith<UpdateFailure> { updates.goBack(before) }
        assertTrue(old.contentEquals(Disk.read(program)), "gone, the program stays")
    }

    @Test
    fun aVersionThatDoesNotStartOrIsAnotherLeavesTheProgramAsItWas() = runBlocking {
        val old = script("notes 1.3.0")
        put(program, old)
        val broken = if (windows) "@exit /b 1\r\n" else "#!/bin/sh\nexit 1\n"
        for (bytes in listOf(script("notes 1.3.9"), script("ide 1.4.0"), broken.encodeToByteArray(), ByteArray(3000) { 7 })) {
            val updates = updates(bytes)
            val downloaded = updates.download("", released(bytes)) {}
            assertEquals(UpdateProblem.DOES_NOT_START, assertFailsWith<UpdateFailure> { updates.install(downloaded, "notes", new) }.problem)
            assertTrue(old.contentEquals(Disk.read(program)))
            assertEquals(setOf(program.name), beside)
        }
    }

    @Test
    fun aVersionThatNeverEndsItsTrialIsNotTaken() = runBlocking {
        val old = script("notes 1.3.0")
        put(program, old)
        val bytes = (if (windows) "@cd /d %SystemRoot%\r\n@ping -n 30 127.0.0.1 >nul\r\n" else "#!/bin/sh\nexec sleep 30\n").encodeToByteArray()
        val updates = ProgramPlace(program, trialTakes = 1.seconds, part = { _, from, length -> bytes.copyOfRange(from.toInt(), from.toInt() + length) })
        val downloaded = updates.download("", released(bytes)) {}
        assertFailsWith<UpdateFailure> { updates.install(downloaded, "notes", new) }
        assertTrue(old.contentEquals(Disk.read(program)))
    }

    /** [more] done by a version once it answered its trial: what putting it in place took is in the seconds given. */
    private fun tookWhileIt(more: String): Double = runBlocking {
        put(program, script("notes 1.3.0"))
        val bytes = script("notes 1.4.0") + more.encodeToByteArray()
        val said = ArrayList<String>()
        val updates = ProgramPlace(program, trialEnds = 1.seconds, part = { _, from, length -> bytes.copyOfRange(from.toInt(), from.toInt() + length) }, log = { said += it })
        val downloaded = updates.download("", released(bytes)) {}
        val steps = ArrayList<UpdateStep>()
        val since = TimeSource.Monotonic.markNow()
        updates.install(downloaded, "notes", new) { steps += it }
        val took = since.elapsedNow()
        assertTrue(bytes.contentEquals(Disk.read(program)))
        assertEquals(listOf(UpdateStep.TRYING, UpdateStep.REPLACING), steps)
        assertTrue(said.any { it.startsWith("version 1.4.0 answered in ") } && said.any { it.startsWith("version 1.4.0 took the program's place in ") }, "$said")
        took.inWholeMilliseconds / 1000.0
    }

    @Test
    fun whatATrialStartedMayHoldItsOutputOpen() {
        val took = tookWhileIt(if (windows) "@start \"\" /b /d %SystemRoot% ping -n 25 127.0.0.1\r\n" else "cd /\nsleep 25 &\n")
        assertTrue(took < 12, "it took $took s")
    }

    @Test
    fun aTrialThatAnsweredIsNotWaitedForToEnd() {
        val took = tookWhileIt(if (windows) "@cd /d %SystemRoot%\r\n@ping -n 25 127.0.0.1 >nul\r\n" else "cd /\nexec sleep 25\n")
        assertTrue(took < 12, "it took $took s")
    }

    @Test
    fun aDownloadCutOffOrChangedIsNotKept() = runBlocking {
        put(program, script("notes 1.3.0"))
        val bytes = script("notes 1.4.0", "x".repeat(5000))
        assertFailsWith<UpdateFailure>("the connection went") { updates(bytes) { from, part -> part.takeIf { from < 2000 } }.download("", released(bytes)) {} }
        assertFailsWith<UpdateFailure>("a part came short") { updates(bytes) { _, part -> part.copyOf(part.size - 1) }.download("", released(bytes)) {} }
        assertFailsWith<UpdateFailure>("other bytes came") { updates(bytes) { from, part -> if (from == 3000L) ByteArray(part.size) else part }.download("", released(bytes)) {} }
        assertEquals(setOf(program.name), beside)
        var missed = 0
        val downloaded = updates(bytes) { from, part -> if (from == 2000L && missed++ < 2) null else part }.download("", released(bytes)) {}
        assertTrue(bytes.contentEquals(Disk.read(downloaded)), "a moment without the network is only a pause")
    }

    @Test
    fun whatAnotherCopyDownloadsNowStays() {
        put(program, script("notes 1.3.0"))
        val now = directory.resolve(if (windows) "notes.77.new.cmd" else "notes.77.new")
        val old = directory.resolve(if (windows) "notes.78.new.cmd" else "notes.78.new")
        for (file in listOf(now, old, directory.resolve("notes.txt"))) Disk.write(file, ByteArray(1))
        Disk.setModified(old, millisNow() - 48 * 60 * 60 * 1000L)
        updates(ByteArray(0)).tidy()
        assertEquals(setOf(program.name, now.name, "notes.txt"), beside)
    }

    @Test
    fun aProgramNamedFromWhereItWasStartedIsFoundWhole() {
        val named = updates(ByteArray(0), FilePath.of("notes"))
        assertEquals(Disk.absolute(FilePath.of("notes")), named.program)
        assertTrue(named.writable())
        assertNull(named.kept)
    }

    @Test
    fun theTrialAnswersBesideTheProgram() = runBlocking {
        put(program, script("notes 1.3.0"))
        val tells = if (windows) "@(echo %TOOLKIT_UPDATE_TRIAL%)>seen\r\n" else "printf '%s' \"\$TOOLKIT_UPDATE_TRIAL\" > seen\n"
        val bytes = script("notes 1.4.0") + tells.encodeToByteArray()
        val updates = updates(bytes)
        val before = updates.install(updates.download("", released(bytes)) {}, "notes", new)
        val answer = FilePath.of(Disk.read(directory.resolve("seen")).decodeToString().trim())
        assertEquals(directory, answer.parent?.parent, "$answer")
        assertEquals(setOf(program.name, before, "seen"), beside)
    }

    @Test
    fun aPlaceThatCannotBeWrittenToIsKnown() {
        Disk.write(directory.resolve("file"), ByteArray(1))
        assertTrue(!updates(ByteArray(0), directory.resolve("file/notes")).writable())
    }

    @Test
    fun whatIsKeptForTheNextRunIsGoneOnceItSaysNothing() {
        put(program, script("notes 1.3.0"))
        val place = updates(ByteArray(0))
        assertNull(place.kept)
        place.kept = "broken 1.4.0"
        assertEquals("broken 1.4.0", place.kept)
        updates(ByteArray(0)).tidy()
        assertEquals("broken 1.4.0", place.kept)
        place.kept = ""
        assertEquals(setOf(program.name), beside)
    }

    /** On a Mac the program is a bundle, released as a zip made with `ditto`. */
    @Test
    fun aMacsBundleIsUnpackedCheckedAndPutInPlace() = runBlocking {
        if (!mac) return@runBlocking
        fun run(vararg command: String) = assertEquals(0, ChildProcess.start(command.toList())!!.let { it.closeInput(); it.waitFor() }, command.joinToString(" "))
        fun bundle(at: FilePath, version: String) {
            Disk.makeDirectories(at.resolve("Contents/MacOS"))
            Disk.write(
                at.resolve("Contents/Info.plist"),
                """<?xml version="1.0" encoding="UTF-8"?><plist version="1.0"><dict><key>CFBundleExecutable</key><string>notes</string><key>CFBundleIdentifier</key><string>com.isycat.notes</string><key>CFBundleShortVersionString</key><string>$version</string></dict></plist>""".encodeToByteArray(),
            )
            put(at.resolve("Contents/MacOS/notes"), script("notes $version"))
            run("/usr/bin/codesign", "--force", "--sign", "-", at.text)
        }
        val app = directory.resolve("My notes.app")
        bundle(app, "1.3.0")
        val made = Disk.temporaryDirectory("release")
        try {
            bundle(made.resolve("notes.app"), "1.4.0")
            run("/usr/bin/ditto", "-c", "-k", "--keepParent", made.resolve("notes.app").text, made.resolve("notes.zip").text)
            val bytes = Disk.read(made.resolve("notes.zip"))
            val updates = updates(bytes, app)
            val before = updates.install(updates.download("", released(bytes)) {}, "notes", new)
            assertTrue(updates.holds(released(bytes)))
            run("/usr/bin/codesign", "--verify", "--deep", "--strict", app.text)
            assertEquals(setOf("My notes.app", before), beside)
            updates.goBack(before)
            assertTrue(!updates.holds(released(bytes)))
            updates.tidy()
            assertEquals(setOf("My notes.app"), beside)
        } finally {
            remove(made)
        }
    }

    @Test
    fun theSystemIsAskedRight() {
        assertTrue(processRuns(processId()))
        assertTrue(!processRuns(2_000_000_011))
        assertNull(environmentOf("TOOLKIT_NO_SUCH_VARIABLE"))
    }
}
