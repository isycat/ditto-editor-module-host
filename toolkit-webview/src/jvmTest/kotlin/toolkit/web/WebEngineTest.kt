package toolkit.web

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import org.junit.Assume
import toolkit.files.Product
import toolkit.files.filePath
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A page drawn by this system's own web engine, through toolkit-web as a program starts it: its text and the style beside
 * it, a text typed over it, a click in it and a link out of it. A machine without the engine, or with no display for it,
 * says so in place of a page: that is checked, and the test then counted as skipped.
 */
class WebEngineTest {
    private val home = Files.createTempDirectory("web-engine-test")
    private val before = System.setProperty(Product.homeProperty, home.toString())

    @AfterTest
    fun removeHome() {
        if (before == null) System.clearProperty(Product.homeProperty) else System.setProperty(Product.homeProperty, before)
        home.toFile().deleteRecursively()
    }

    private fun page(body: String) = "<!doctype html><link rel=stylesheet href=page.css><body>$body"

    private fun colour(image: Image, x: Int, y: Int): Int = Bitmap.makeFromImage(image).use { it.getColor(x, y) and 0xFFFFFF }

    @Test
    fun aPageIsDrawnFollowsItsTextAndTheClicksInIt() {
        val file = home.resolve("page.html")
        // The file's own text is never what shows: the program's is.
        Files.writeString(file, page("<p>on the disk"))
        Files.writeString(home.resolve("page.css"), "body { margin: 0; background: #102030 } div, a { position: absolute; left: 0; width: 100px; height: 50px } .on { background: #ff0000 }")
        val engine = checkNotNull(WebEngine.start()) { "no toolkit-web for this system" }
        val news = Channel<WebNews>(Channel.UNLIMITED)
        try {
            runBlocking {
                val listening = launch { engine.news.collect { news.send(it) } }
                engine.ask(WebMessage.size(400, 300, 1f))
                engine.show(addressOf(file.filePath), page("<div onclick=\"this.className='on'\"></div><a href=other.html style='top:100px'>other</a>"))
                val failed = Channel<WebNews.Failed>(1)

                /** Waits for a picture [holds] is true of; null where the engine said why there is none. */
                suspend fun picture(what: String, holds: (Image) -> Boolean): Image? {
                    val shown = launch { engine.picture.filterNotNull().collect { engine.ask(WebMessage.taken()) } }
                    try {
                        return withTimeout(60_000) {
                            var found: Image? = null
                            while (found == null) {
                                val said = news.tryReceive().getOrNull()
                                if (said is WebNews.Failed) {
                                    failed.trySend(said)
                                    return@withTimeout null
                                }
                                found = engine.picture.value?.takeIf(holds)
                                if (found == null) delay(10)
                            }
                            found
                        }
                    } catch (late: TimeoutCancellationException) {
                        throw AssertionError("no picture of $what: ${engine.picture.value?.let { "${it.width}x${it.height}, ${colour(it, 5, 5).toString(16)}, ${colour(it, 300, 200).toString(16)}" }}", late)
                    } finally {
                        shown.cancel()
                    }
                }

                val first = picture("the page and its style") { it.width == 400 && it.height == 300 && colour(it, 300, 200) == 0x102030 }
                if (first == null) {
                    val why = failed.receive()
                    assertTrue(why.why == WebFailure.NO_ENGINE || why.why == WebFailure.NO_DISPLAY, "the engine ended: ${why.said}")
                    listening.cancel()
                    Assume.assumeTrue("no page is drawn on this machine: ${why.said}", false)
                }
                fun click(x: Float, y: Float) {
                    engine.ask(WebMessage.mouse(WebMessage.MOVE, 0, 0, 0, 0, x, y))
                    engine.ask(WebMessage.mouse(WebMessage.DOWN, 1, 1, 0, 1, x, y))
                    engine.ask(WebMessage.mouse(WebMessage.UP, 1, 1, 0, 0, x, y))
                }
                click(50f, 25f)
                picture("what the click did") { colour(it, 5, 5) == 0xFF0000 }

                while (news.tryReceive().isSuccess) continue
                click(20f, 110f)
                val link = withTimeout(20_000) { news.receiveAsFlow().filterIsInstance<WebNews.Link>().first() }
                assertEquals(addressOf(home.resolve("other.html").filePath), link.address)

                engine.show(addressOf(file.filePath), page("<div style='background:#00ff00'></div>"))
                picture("the text typed over it") { colour(it, 5, 5) == 0x00FF00 && colour(it, 300, 200) == 0x102030 }
                listening.cancel()
            }
        } finally {
            engine.end()
        }
    }
}
