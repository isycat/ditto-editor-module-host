package toolkit.ui

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import toolkit.bugs.BugReports
import toolkit.bugs.BugSource
import toolkit.bugs.FeedbackType
import toolkit.bugs.Vibe
import toolkit.text.English
import toolkit.text.Languages
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The feedback card in the languages the host has it in, for a program that offers them and translates nothing of it. */
@OptIn(ExperimentalTestApi::class)
class FeedbackLanguagesTest {
    private val store = BugReports(Files.createTempDirectory("feedback-languages"))

    @AfterTest
    fun forget() {
        BugReports.source = null
        Languages.current = English
    }

    private fun picture() = org.jetbrains.skia.Bitmap().apply {
        allocPixels(org.jetbrains.skia.ImageInfo.makeN32Premul(1280, 720))
        erase(0xFF26243A.toInt())
        setImmutable()
    }

    /** Japanese, as every one of its texts differs from the English; that the others have the same ones is toolkit-text's to test. */
    private fun japanese() {
        Languages.add("ja", listOf("language-name = 日本語\n"))
        Languages.current = assertNotNull(Languages.named("ja"))
    }

    @Test
    fun everyTextOfTheCardIsTranslated() {
        japanese()
        val sources = listOf("BugReportLayer.kt", "FeedbackChoices.kt", "MarkupView.kt", "Markup.kt").map { File("src/commonMain/kotlin/toolkit/ui/$it").readText() }
        val written = Regex("\"([^\"\\\\\\n]*)\"\\.loc\\b(?:\\(context = \"([^\"]*)\"\\))?")
        val texts = sources.flatMap { source -> written.findAll(source).map { it.groupValues[1] to it.groupValues[2].ifEmpty { null } } }.toMutableSet()
        assertTrue(texts.size > 50, "$texts")
        for (command in MarkupCommand.entries) texts += listOf(command.title to null, command.explains to null)
        for (kind in MarkKind.entries) texts += listOf(kind.title to null, kind.noun to null)
        for (type in FeedbackType.entries) texts += listOf(type.label to null, asking(type) to null)
        for (vibe in Vibe.FACES + Vibe.CONFUSED) texts += vibe.label to null
        assertEquals(emptyList(), texts.filter { (text, context) -> Languages.current.text(text, context, emptyArray()) == English.text(text, context, emptyArray()) })
    }

    @Test
    fun theCardShowsNoEnglish() = runComposeUiTest {
        japanese()
        BugReports.source = BugSource("editor", "abc1234", "Sample") { "/projects/witchy" }
        val reporter = BugReporter(CoroutineScope(Dispatchers.Swing), capture = { picture() }, filer = { store.filer }, source = { BugReports.source })
        setContent { BugReportLayer(reporter) }
        java.awt.EventQueue.invokeAndWait(reporter::start)
        java.awt.EventQueue.invokeAndWait {}
        waitUntil { reporter.draft != null }
        waitForIdle()
        val said = mutableListOf<String>()
        fun read(node: SemanticsNode) {
            said += node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            said += node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            node.children.forEach(::read)
        }
        onAllNodes(isRoot()).fetchSemanticsNodes().forEach(::read)
        assertTrue("フィードバックを送る" in said, "$said")
        // Keys, a Mac's as well, sizes and the program's name read alike in every language.
        assertEquals(emptyList(), said.filter { text -> Regex("[A-Za-z]{2,}").findAll(text.replace("（Delete）", "")).any { it.value !in listOf("Enter", "Shift", "Esc", "Ctrl", "Cmd", "Option", "Del", "Sample") } })
    }
}
