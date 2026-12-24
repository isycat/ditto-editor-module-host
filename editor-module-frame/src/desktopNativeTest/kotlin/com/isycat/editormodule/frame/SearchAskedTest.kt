@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.sample.NoteModule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.cinterop.toKString
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath

/**
 * A document of a native program asks for quick search ([com.isycat.editormodule.extension.DocumentContext.quickSearch],
 * EDITOR-88): this test program again, as [SearchAskedChild], in the program's standard frame ([runEditor]).
 */
class SearchAskedTest {
    private val directory by lazy { Disk.temporaryDirectory("search-asked") }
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

    /** What the child said once it was done in [mode]; null where no window may open. */
    private fun ran(mode: String): String? {
        if (!mayOpenWindows()) return null.also { println("skipped: somebody may sit at this screen") }
        val run = TestChild(mode, directory, "SearchAskedChild").also { child = it }
        val asked = TimeSource.Monotonic.markNow()
        while (!exists(directory.resolve(SAID))) {
            check(run.ended() == null) { "it ended before it was done; it said ${run.output()}" }
            check(asked.elapsedNow() < 60.seconds) { "it was not done in 60 s" }
            platform.posix.usleep(20_000u)
        }
        return Disk.read(directory.resolve(SAID)).decodeToString()
    }

    @Test
    fun quickSearchOpensEachTimeADocumentAsks() {
        assertEquals("opened, opened again", ran("host's") ?: return)
    }

    @Test
    fun aProgramsOwnSearchOpensInPlaceOfTheHosts() {
        val said = ran("own") ?: return
        assertTrue(said.startsWith("own: ") && "New" in said.removePrefix("own: ").split("|"), said)
    }
}

/** The program [SearchAskedTest] runs: this test program with this test alone, told by its environment whose search it has. Nothing in any other run. */
class SearchAskedChild {
    @Test
    fun runAsTold() {
        val mode = platform.posix.getenv(SystemEndChild.MODE)?.toKString() ?: return
        val directory = FilePath.of(platform.posix.getenv(SystemEndChild.DIRECTORY)!!.toKString())
        var own: String? = null
        val program = EditorProgram(
            id = "search-asked-test", name = "Search asked", start = {},
            search = if (mode == "own") { found -> own = found().joinToString("|") { it.title } } else null,
        )
        runEditor(program, emptyArray(), listOf<EditorExtension>(NoteModule()), home = directory.resolve("home"), makeDocuments = { session ->
            session.standardDocuments().also { documents ->
                session.scope.launch {
                    suspend fun came(ready: () -> Boolean) = withTimeoutOrNull(10_000) { while (!ready()) delay(20) } != null
                    documents.new(NoteModule.NoteType)
                    came { documents.front is NoteModule.Note }
                    documents.documentContext.quickSearch()
                    val said = when {
                        !came { own != null || documents.searchDismiss != null } -> "nothing opened"
                        documents.searchDismiss != null -> {
                            documents.searchDismiss?.invoke()
                            came { documents.searchDismiss == null }
                            documents.documentContext.quickSearch()
                            if (came { documents.searchDismiss != null }) "opened, opened again" else "opened once"
                        }
                        else -> "own: $own"
                    }
                    // Whole at once: the test reads it as soon as it is there.
                    Disk.write(directory.resolve("$SAID.part"), said.encodeToByteArray())
                    platform.posix.rename(directory.resolve("$SAID.part").text, directory.resolve(SAID).text)
                }
            }
        })
    }
}

private const val SAID = "said"
