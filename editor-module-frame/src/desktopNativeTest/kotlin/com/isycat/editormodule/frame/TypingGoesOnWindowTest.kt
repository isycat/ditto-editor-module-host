package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.bugs.BugFiler
import toolkit.bugs.BugSource
import toolkit.files.FilePath
import toolkit.ui.BugFile
import toolkit.ui.BugReportLayer
import toolkit.ui.BugReporter
import toolkit.ui.LocalFilesToAttach
import toolkit.ui.Notice
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertTrue

/** In a native window, typing goes on where it was once a notice, or F12's card, is put away (EDITOR-110). */
class TypingGoesOnWindowTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private var typed by mutableStateOf("")
    private val state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = testPlatform())
    private val reporter = BugReporter(
        CoroutineScope(NativeDesktop.mainThread),
        capture = { org.jetbrains.skia.Bitmap().apply { allocN32Pixels(40, 30) } },
        filer = { BugFiler { _, _, _, _, _, _, _, _, _ -> "reports" } },
        source = { BugSource("notes", "1", "Notes") },
    )

    @Test
    fun afterANoticeIsClosed() = inWindow { hand ->
        state.notice = Notice("Exported 4 files")
        waitFor("the notice") { at("Exported 4 files") != null }
        hand.click(at("Close")!!)
        waitFor("the notice's going") { at("Exported 4 files") == null }
    }

    @Test
    fun afterANoticeIsClosedByTheKeys() = inWindow { hand ->
        state.notice = Notice("Exported 4 files")
        waitFor("the notice") { at("Exported 4 files") != null }
        // As Tab brings it from a view that doesn't type a tab.
        node("Close")!!.config[SemanticsActions.RequestFocus].action!!.invoke()
        waitFor("the keyboard on its button") { focused("Close") }
        press(hand, Key.Enter)
        waitFor("the notice's going") { at("Exported 4 files") == null }
        waitFor("the keyboard in the field") { !focused("Close") && window.semanticsOwners.any { owner -> owner.getAllSemanticsNodes(mergingEnabled = false).any { it.config.getOrNull(SemanticsProperties.EditableText) != null && it.config.getOrNull(SemanticsProperties.Focused) == true } } }
    }

    private fun node(name: String) = window.semanticsOwners.firstNotNullOfOrNull { owner ->
        owner.getAllSemanticsNodes(mergingEnabled = true).firstOrNull { name in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() && SemanticsActions.RequestFocus in it.config }
    }

    /** Whether the button of that name has the keyboard. */
    private fun focused(name: String) = node(name)?.config?.getOrNull(SemanticsProperties.Focused) == true

    @Test
    fun afterAFeedbackNoteIsClosed() = inWindow { hand ->
        press(hand, Key.F12)
        waitFor("the card") { at("Save feedback") != null }
        hand.type("w")
        hand.click(at("Bug")!!)
        waitFor("its type") { reporter.draft?.type != null }
        delay(100)
        hand.click(at("Save feedback")!!)
        waitFor("the note") { at("Feedback saved in reports") != null }
        hand.click(at("Close")!!)
        waitFor("the note's going") { at("Feedback saved in reports") == null }
    }

    @Test
    fun afterTheFeedbackCardIsPutAway() = inWindow { hand ->
        press(hand, Key.F12)
        waitFor("the card") { at("Give feedback") != null }
        hand.type("w")
        waitFor("what is typed in the card") { reporter.draft?.description == "w" }
        press(hand, Key.Escape)
        waitFor("the card's going") { at("Give feedback") == null }
    }

    @Test
    fun afterTheFeedbackCardIsCancelledWithTheMouse() = inWindow { hand ->
        press(hand, Key.F12)
        waitFor("the card") { at("Give feedback") != null }
        hand.click(at("Cancel")!!)
        waitFor("the card's going") { at("Give feedback") == null }
    }

    @Test
    fun inTheFeedbackCardAfterAFileIsAttached() = inWindow { hand ->
        press(hand, Key.F12)
        waitFor("the card") { at("Attach files") != null }
        hand.type("w")
        hand.click(at("Attach files")!!)
        waitFor("the file") { at("notes.txt") != null }
        hand.type("x")
        waitFor("what is typed after it") { reporter.draft?.description == "wx" }
        press(hand, Key.Escape)
        waitFor("the card's going") { at("Give feedback") == null }
    }

    private fun press(hand: StagedInput, key: Key) {
        hand.key(key, true)
        hand.key(key, false)
    }

    private lateinit var window: OwnWindow

    /** Types a letter in the field the window shows, does what [between] does, and types another. */
    private fun inWindow(between: suspend (StagedInput) -> Unit) {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        val program = EditorProgram("notes", "Notes") {
            Column(Modifier.fillMaxSize()) {
                BasicText("Write below", Modifier.height(150.dp))
                BasicTextField(typed, { typed = it }, Modifier.fillMaxWidth().height(60.dp))
            }
        }
        val keys = InputRouter(state, TextFocus()) {}
        runWindow("Typing", DpSize(1000.dp, 700.dp), null) { own ->
            window = own
            EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}, onPreviewKey = { reporter.holds(it) || !keys.binds(it) && reporter.key(it) })
            CompositionLocalProvider(LocalFilesToAttach provides { listOf(BugFile("notes.txt", 1200) { ByteArray(0) }) }) { toolkit.ui.EditorTheme { BugReportLayer(reporter) } }
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        val hand = own.stagedInput()
                        waitFor("the field") { at("Write below") != null }
                        hand.click(own.texts().first { it.text == "Write below" }.bounds.bottomLeft + Offset(100f, 20f))
                        hand.type("a")
                        waitFor("the first letter") { typed == "a" }
                        between(hand)
                        hand.type("b")
                        waitFor("the letter typed after it") { typed.length == 2 && 'b' in typed }
                        done = true
                    } catch (thrown: Throwable) {
                        failure = thrown
                    } finally {
                        endWindow(own.quit)
                    }
                }
            }
        }
        failure?.let { throw it }
        assertTrue(done, "the test ran to its end")
    }

    /** Where the window shows [text], or has a button of that name. */
    private fun at(text: String): Offset? = window.texts().find { it.text == text }?.bounds?.center ?: window.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = false) }
        .find { text in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }?.boundsInRoot?.center

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(5_000) { while (!ready()) delay(5) } ?: error("no $what in 5 s: typed \"$typed\", in the card \"${reporter.draft?.description}\"; ${window.texts().map { it.text }}")
    }
}
