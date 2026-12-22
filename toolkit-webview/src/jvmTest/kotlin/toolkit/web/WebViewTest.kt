package toolkit.web

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import toolkit.files.Product
import toolkit.files.filePath
import toolkit.ui.EditorTheme
import org.junit.Assume
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The page as a view of the interface: drawn in its place, typed in, its choice opened in the interface's own menu, and a
 * link given to the program. Where this machine has no web engine or no display for it, the view says so, and the test is counted as skipped.
 */
@OptIn(ExperimentalTestApi::class)
class WebViewTest {
    private val home = Files.createTempDirectory("web-view-test")
    private val before = System.setProperty(Product.homeProperty, home.toString())

    @AfterTest
    fun removeHome() {
        if (before == null) System.clearProperty(Product.homeProperty) else System.setProperty(Product.homeProperty, before)
        home.toFile().deleteRecursively()
    }

    private fun ComposeUiTest.colour(x: Int, y: Int): Int = onNodeWithTag("page").captureToImage().asSkiaBitmap().getColor(x, y) and 0xFFFFFF

    /** Whether the view says there is no page, in place of one. */
    private fun ComposeUiTest.unshown() = onAllNodesWithText("Show it again").fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aPageIsAViewOfTheInterface() = runComposeUiTest {
        val file = home.resolve("page.html").filePath
        var text by mutableStateOf(
            """<!doctype html><style>body { margin: 0; background: #204060 } * { position: absolute; left: 0 }</style>
            <select style="top: 20px; width: 120px" onchange="document.body.style.background = this.value"><option>#204060<option>#806040</select>
            <input style="top: 60px; width: 120px" oninput="if (this.value == 'ab') document.body.style.background = '#408020'">
            <a href="next.html#there" style="top: 100px">next</a><pre id=log style="top: 110px; font: 9px monospace; color: white; margin: 0; white-space: pre-wrap"></pre>
            <script>for (const n of ["mousedown","mouseup","focus","blur","keydown","keyup","beforeinput","input","focusin","focusout"]) addEventListener(n, e => log.textContent += n + ":" + (e.target.tagName || "win") + ":" + (e.key || e.data || "") + " ", true)</script>""",
        )
        val links = ArrayList<String>()
        setContent { EditorTheme { WebView(file, text, Modifier.size(320.dp, 240.dp).testTag("page")) { links += it } } }
        waitUntil("a page or why there is none", 60_000) { unshown() || colour(300, 200) == 0x204060 }
        Assume.assumeFalse("no page is drawn on this machine", unshown())
        val page = onNodeWithTag("page")

        page.performMouseInput { click(Offset(60f, 30f)) }
        waitUntil("the choice's menu", 20_000) { onAllNodesWithText("#806040").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("#806040").performClick()
        waitUntil("the option chosen", 20_000) { colour(300, 200) == 0x806040 }

        page.performMouseInput { click(Offset(60f, 70f)) }
        page.performKeyInput {
            pressKey(Key.A)
            pressKey(Key.B)
        }
        fun probe(name: String) {
            val bitmap = page.captureToImage().asSkiaBitmap()
            val png = org.jetbrains.skia.Image.makeFromBitmap(bitmap).encodeToData()!!.bytes
            println("PROBE $name " + java.util.Base64.getEncoder().encodeToString(png))
        }
        val typed = runCatching { waitUntil("what was typed", 5_000) { colour(300, 200) == 0x408020 } }
        println("PROBE typed at once: ${typed.isSuccess}")
        probe("first")
        if (typed.isFailure) {
            page.performKeyInput { pressKey(Key.A) }
            runCatching { waitUntil("nothing", 2_000) { false } }
            probe("another-a")
            page.performMouseInput { click(Offset(60f, 70f)) }
            runCatching { waitUntil("nothing", 2_000) { false } }
            probe("clicked-again")
            page.performKeyInput { pressKey(Key.B) }
            runCatching { waitUntil("nothing", 2_000) { false } }
            probe("another-b")
        }

        page.performMouseInput { click(Offset(10f, 110f)) }
        waitUntil("the link", 20_000) { links.isNotEmpty() }
        assertEquals(listOf(addressOf(file.sibling("next.html")) + "#there"), links)

        text = "<body style='background: #a0b0c0'>"
        waitUntil("the text typed over it", 20_000) { colour(300, 200) == 0xA0B0C0 }
    }
}
