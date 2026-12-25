package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostRecovery
import com.isycat.editormodule.host.Runs
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume
import toolkit.files.FilePath
import toolkit.files.filePath
import toolkit.ui.OffScreen
import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * An editor whose interface fails keeps its documents' unsaved work, up to the failure, and its crash report, and ends,
 * whatever keeping the work does (EDITOR-85). Each in a process of its own, which it ends.
 */
class FailedEditorTest {
    /** What the last editor said, with its log: why it kept less than it should have. */
    private var output = ""

    /** The work an editor that failed [how] left, by its document's title, and its crash report. */
    private fun leftBy(how: String): Pair<List<Pair<String, String>>, String> {
        // It runs as for a person, its window on the screen, where a check's run keeps nothing.
        Assume.assumeTrue("a private display", OffScreen.privateDisplay)
        val home = Files.createTempDirectory("failed-editor")
        try {
            val note = home.resolve("a.note").also { it.writeText("note:") }
            val windows = System.getProperty("os.name").lowercase().startsWith("windows")
            val java = Path.of(System.getProperty("java.home"), "bin", if (windows) "java.exe" else "java").toString()
            val options = ManagementFactory.getRuntimeMXBean().inputArguments.filter { it.startsWith("-D") || it.startsWith("--") }
            val said = home.resolve("said.log")
            val process = ProcessBuilder(
                listOf(java) + options + "-Dtoolkit.crash.directory=${home.resolve("crashes")}" +
                    listOf("-cp", System.getProperty("java.class.path"), FailingEditor::class.java.name, how, home.toString(), note.toString()),
            ).redirectErrorStream(true).redirectOutput(said.toFile()).start()
            val ended = process.waitFor(HUNG_SECONDS, TimeUnit.SECONDS)
            if (!ended) process.destroyForcibly().waitFor()
            assertTrue(ended, "it ran on after its interface had failed:\n${said.readText()}")
            assertEquals(1, process.exitValue(), said.readText())
            val left = runBlocking { HostRecovery(home.resolve("recovery").filePath, runs = Runs.ended("next")).left() }
            // A machine at full load may hold the interface up for longer than its watch lets pass, which leaves a report of its own.
            val reports = Files.walk(home.resolve("crashes")).use { files -> files.filter { it.fileName.toString() == "report.txt" && !Files.exists(it.resolveSibling(".seen")) && !it.parent.fileName.toString().endsWith("-stall") }.toList() }
            output = said.readText() + Files.walk(home).use { files -> files.filter { it.toString().endsWith(".log") && it != said }.toList() }.joinToString("") { it.readText() }
            return left.map { it.title to Path.of(it.copy.text).readText() } to (reports.singleOrNull() ?: error("one report of the failure, not $reports; it said: $output")).readText()
        } finally {
            home.toFile().deleteRecursively()
        }
    }

    private fun keepsItsWork(how: String) {
        val (left, report) = leftBy(how)
        assertEquals(listOf("a.note" to "note: kept edited"), left, "the work up to the failure, once; it said: $output")
        assertTrue("the interface failed" in report, report)
    }

    @Test
    fun anEffectThatFailsKeepsTheWork() = keepsItsWork("effect")

    @Test
    fun aCompositionThatFailsKeepsTheWork() = keepsItsWork("composition")

    @Test
    fun aDrawingThatGoesOnFailingKeepsTheWork() = keepsItsWork("drawing")

    @Test
    fun keepingTheWorkThatFailsKeepsWhatWasKeptAndTheReport() {
        val (left, report) = leftBy("broken")
        assertEquals(listOf("a.note" to "note: kept"), left)
        assertTrue("the interface failed" in report, report)
    }

    @Test
    fun keepingTheWorkThatNeverEndsDoesNotKeepTheProgramFromEnding() {
        val (left, report) = leftBy("hung")
        assertEquals(listOf("a.note" to "note: kept"), left)
        assertTrue("the interface failed" in report, report)
    }

    private companion object {
        const val HUNG_SECONDS = 60L
    }
}

/** Notes, run as a person runs them, whose interface fails as it is told with a note edited since its last copy. */
object FailingEditor {
    private var failing by mutableStateOf(false)
    private var documents: HostDocuments? = null
    private var note: NoteModule.Note? = null
    private var how = ""

    /** A note whose copy goes as the run is told, once its interface has failed. */
    private class Told(val of: NoteModule.Note) : EditorDocument by of {
        override fun crashCopy(): DocumentSnapshot? {
            if (failing) when (how) {
                "broken" -> error("it can't be kept")
                "hung" -> Thread.sleep(Long.MAX_VALUE)
            }
            return of.snapshot()
        }
    }

    private object Notes : FileDocumentType by NoteModule.NoteType {
        override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument =
            Told((NoteModule.NoteType.open(context, file) as NoteModule.Note).also { note = it })
    }

    @JvmStatic
    fun main(args: Array<String>) {
        how = args[0]
        val home = Path.of(args[1])
        val module = object : EditorExtension {
            override val id = "test.failing"
            override val name = "Notes"
            override val apiVersion = EditorModuleApi.VERSION
            override fun install(host: EditorExtensionHost) = host.files(Notes)
        }
        val program = EditorProgram("failing-notes", "Notes", statusBar = { state -> documents = state }) {}
        runEditor(program, arrayOf(args[2]), listOf(module), home, main = {
            if (failing && how != "effect" && how != "drawing") error("the interface failed")
            Spacer(Modifier.fillMaxSize().drawBehind { if (failing && how == "drawing") error("the interface failed") })
            LaunchedEffect(Unit) {
                while (note == null || documents == null) delay(10)
                note!!.add("kept")
                withFrameNanos {}
                documents!!.keepUnsaved()
                val recovery = home.resolve("recovery")
                while (!Files.exists(recovery) || Files.walk(recovery).use { files -> files.noneMatch { it.toString().endsWith(".from") } }) delay(10)
                note!!.add("edited")
                failing = true
                if (how == "effect") error("the interface failed")
            }
        })
    }
}
