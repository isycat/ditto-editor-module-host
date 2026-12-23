package toolkit.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import toolkit.text.Catalog
import toolkit.text.English
import toolkit.text.Languages
import toolkit.text.messageId

/** The notice of a crash and its Submit report button, pressed as a person does. */
@OptIn(ExperimentalTestApi::class)
class CrashCardTest {
    private val crash = CrashShown("at 16:57, 22 December", "access violation", "/home/you/.sample/crashes/1", 0)

    @AfterTest
    fun english() {
        Languages.current = English
    }

    /** The sending's work reaches the interface through AWT's queue. */
    private fun settle() = java.awt.EventQueue.invokeAndWait {}

    @Test
    fun submittingSendsOnceAndThenPutsTheNoticeAway() = runComposeUiTest {
        val answered = CountDownLatch(1)
        var sends = 0
        var sent = 0
        val sending = CrashSending(CoroutineScope(Dispatchers.Swing), onSent = { sent++ }) {
            sends++
            answered.await()
        }
        setContent { CrashCard("Sample", crash, sending, copy = {}, reveal = {}, onClose = {}) }
        onNodeWithText("Submit report").performClick()
        onNodeWithText("Opening your browser…").assertExists()
        sending.start()
        answered.countDown()
        waitUntil(timeoutMillis = 5_000) { settle(); sent == 1 }
        assertEquals(1, sends)
    }

    @Test
    fun aFailureIsSaidAndTheCrashCanBeSubmittedAgain() = runComposeUiTest {
        var sent = 0
        var offline = true
        val sending = CrashSending(CoroutineScope(Dispatchers.Swing), onSent = { sent++ }) { check(!offline) { "could not reach dittoSPACE" } }
        setContent { CrashCard("Sample", crash, sending, copy = {}, reveal = {}, onClose = {}) }
        onNodeWithText("Submit report").performClick()
        waitUntil(timeoutMillis = 5_000) { settle(); sending.failed != null }
        onNodeWithText("The crash report could not be submitted: could not reach dittoSPACE").assertExists()
        assertEquals(0, sent)
        offline = false
        onNodeWithText("Submit report").performClick()
        waitUntil(timeoutMillis = 5_000) { settle(); sent == 1 }
    }

    @Test
    fun theProgramsNameReadsInTheLanguageInUse() = runComposeUiTest {
        Languages.current = Catalog.of("de", listOf("${messageId("{program} closed unexpectedly", null)} = { \$program } wurde unerwartet beendet\n${messageId("the sample editor", null)} = Der Beispieleditor"))
        setContent { CrashCard("the sample editor", crash, null, copy = {}, reveal = {}, onClose = {}) }
        onNodeWithText("Der Beispieleditor wurde unerwartet beendet").assertExists()
    }

    @Test
    fun theCauseReadsInTheLanguageInUse() = runComposeUiTest {
        Languages.current = Catalog.of(
            "de",
            listOf(
                "${messageId("Its last run ended {time}: {summary}", null)} = Zuletzt beendet { \$time }: { \$summary }\n" +
                    "${messageId("the process ended without saying why", null)} = der Prozess endete ohne Angabe von Gründen\n" +
                    "${messageId("the process ended without running its shutdown: {how}", null)} = der Prozess endete, ohne herunterzufahren: { \$how }",
            ),
        )
        var summary by mutableStateOf("the process ended without saying why")
        setContent { CrashCard("Sample", CrashShown("12:00", summary, "/crashes/1", 0), null, copy = {}, reveal = {}, onClose = {}) }
        onNodeWithText("Zuletzt beendet 12:00: der Prozess endete ohne Angabe von Gründen").assertExists()
        summary = "the process ended without running its shutdown: ended by signal 9 (Killed)"
        onNodeWithText("Zuletzt beendet 12:00: der Prozess endete, ohne herunterzufahren: ended by signal 9 (Killed)").assertExists()
        for (other in listOf("access violation", "IllegalStateException: no {{name}} in {this}")) {
            summary = other
            onNodeWithText("Zuletzt beendet 12:00: $other").assertExists()
        }
    }

    @Test
    fun aProgramThatSendsNoneOffersNoButton() = runComposeUiTest {
        setContent { CrashCard("Sample", crash, null, copy = {}, reveal = {}, onClose = {}) }
        onNodeWithText("Submit report").assertDoesNotExist()
        onNodeWithText("Close").assertExists()
    }
}
