@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.sample.NoteModule
import kotlinx.cinterop.toKString
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.Product
import toolkit.ui.Notice
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** F12's card in a native program's standard frame ([runEditor]) attaches files, and what it says after stands clear of the window's notice: this test program again, as [FeedbackFilesChild]. */
class FeedbackFilesTest {
    private val directory by lazy { Disk.temporaryDirectory("feedback-files") }
    private var child: TestChild? = null

    @AfterTest
    fun clean() {
        child?.kill()
        if (mayOpenWindows()) deleteAll(directory)
    }

    private fun deleteAll(path: FilePath) {
        if (Disk.kind(path) == FileKind.DIRECTORY) for (entry in Disk.entries(path)) deleteAll(entry.path)
        Disk.delete(path)
    }

    @Test
    fun theCardOfTheProgramsOwnWindowAttachesFiles() = assertEquals("attaches", ran("card") ?: "attaches")

    @Test
    fun whatIsSaidOfFeedbackStandsBelowTheWindowsNotice() = assertEquals("below", ran("notice") ?: "below")

    /** What the child said in [mode]; null where no window may open. */
    private fun ran(mode: String): String? {
        if (!mayOpenWindows()) return null.also { println("skipped: somebody may sit at this screen") }
        val run = TestChild(mode, directory, "FeedbackFilesChild").also { child = it }
        val asked = TimeSource.Monotonic.markNow()
        while (!exists(directory.resolve(ANSWER))) {
            check(run.ended() == null) { "it ended before it was done; it said ${run.output()}" }
            check(asked.elapsedNow() < 60.seconds) { "it was not done in 60 s" }
            platform.posix.usleep(20_000u)
        }
        return Disk.read(directory.resolve(ANSWER)).decodeToString()
    }
}

/** The program [FeedbackFilesTest] runs, told so by its environment. Nothing in any other run. */
class FeedbackFilesChild {
    @Test
    fun runAsTold() {
        val mode = platform.posix.getenv(SystemEndChild.MODE)?.toKString() ?: return
        val directory = FilePath.of(platform.posix.getenv(SystemEndChild.DIRECTORY)!!.toKString())
        // Feedback is saved in the product's directory, which [TestChild] puts in the test's own.
        Product.start("toolkit-test", "isycat")
        val program = EditorProgram(id = "feedback-files-test", name = "Feedback files", start = {})
        runEditor(program, emptyArray(), listOf<EditorExtension>(NoteModule()), home = directory.resolve("home"), makeDocuments = { session ->
            session.standardDocuments().also { documents ->
                session.scope.launch {
                    fun shown() = StagedHand.window(null)?.texts().orEmpty()
                    fun texts() = shown().map { it.text }
                    suspend fun came(ready: () -> Boolean) = withTimeoutOrNull(10_000) { while (!ready()) delay(20) } != null
                    // The card grows as its picture of the window comes, and moves what is below it.
                    suspend fun resting(text: String): Offset {
                        fun place() = shown().first { it.text == text }.bounds.center
                        var at = place()
                        var since = TimeSource.Monotonic.markNow()
                        withTimeoutOrNull(10_000) {
                            while (since.elapsedNow() < 500.milliseconds) {
                                delay(20)
                                val now = place()
                                if (now != at) since = TimeSource.Monotonic.markNow()
                                at = now
                            }
                        }
                        return at
                    }
                    documents.new(NoteModule.NoteType)
                    came { documents.front is NoteModule.Note && texts().isNotEmpty() }
                    val hand = StagedInput { StagedHand.window(null) }
                    hand.key(Key.F12, true)
                    hand.key(Key.F12, false)
                    val said = when {
                        !came { "Give feedback" in texts() } -> "no card among ${texts()}"
                        !came { "Attach files" in texts() } -> "no button among ${texts()}"
                        mode == "card" -> "attaches"
                        else -> {
                            documents.notice = Notice("Main had changes not saved")
                            hand.type("Words")
                            hand.click(resting("Bug"))
                            delay(200)
                            hand.click(resting("Save feedback"))
                            if (!came { texts().any { it.startsWith("Feedback saved in") } && "Main had changes not saved" in texts() }) "not both among ${shown().map { "${it.text} ${it.bounds}" }}"
                            else {
                                delay(300)
                                val note = shown().first { it.text.startsWith("Feedback saved in") }.bounds
                                val notice = shown().first { it.text == "Main had changes not saved" }.bounds
                                if (note.top >= notice.bottom) "below" else "the note at $note, the notice at $notice"
                            }
                        }
                    }
                    // Whole at once: the test reads it as soon as it is there.
                    Disk.write(directory.resolve("$ANSWER.part"), said.encodeToByteArray())
                    platform.posix.rename(directory.resolve("$ANSWER.part").text, directory.resolve(ANSWER).text)
                }
            }
        })
    }
}

private const val ANSWER = "answer"
