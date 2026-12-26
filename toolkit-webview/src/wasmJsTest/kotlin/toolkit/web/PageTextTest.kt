package toolkit.web

import kotlinx.coroutines.test.runTest
import toolkit.files.BrowserFileStore
import toolkit.files.FilePath
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a page's text has put into it, out of the browser's own files. */
class PageTextTest {
    private val directory = FilePath.of("/page-text")

    private suspend fun file(name: String, text: String) {
        val path = directory.resolve(name)
        BrowserFileStore.makeDirectories(path.parent!!)
        BrowserFileStore.write(path, text.encodeToByteArray())
    }

    private suspend fun page(text: String, within: FilePath = directory) =
        PageText(BrowserFileStore, directory.resolve("site/a page.html"), within, PageText.Kept()).of(text, "first()")

    private fun held(type: String, text: String) = "data:$type;base64,${Base64.encode(text.encodeToByteArray())}"

    @Test
    fun thePagesFilesArePutIn() = runTest {
        file("site/pic one.svg", "<svg/>")
        file("site/app.js", "go()")
        file("shared/back.png", "back")
        file("shared/more.css", "b{background:url(back.png)}")
        file("site/style.css", "@import '../shared/more.css'; a{fill:url(#own)}")
        val page = page("""<!DOCTYPE html><link rel="stylesheet" href="style.css"><img src="pic%20one.svg?x" srcset="pic%20one.svg 1x, none.png 2x"><script src="app.js" integrity="sha256-x"></script><p style="background:url('../shared/back.png')">""")
        assertTrue(page.startsWith("<!DOCTYPE html><html><head><script>first()</script><base href=\"file:///page-text/site/a%20page.html\">"), page)
        val picture = held("image/svg+xml", "<svg/>")
        assertContains(page, "src=\"$picture\"")
        assertContains(page, "srcset=\"$picture 1x, none.png 2x\"")
        assertContains(page, "<script src=\"${held("text/javascript", "go()")}\"></script>")
        val back = held("image/png", "back")
        assertContains(page, "background:url(&quot;$back&quot;)")
        val more = held("text/css", "b{background:url(\"$back\")}")
        assertContains(page, "href=\"${held("text/css", "@import url(\"$more\"); a{fill:url(#own)}")}\"")
    }

    @Test
    fun modulesReachOneAnotherInCircles() = runTest {
        file("site/m/a.js", "import {b} from './b.js'; import x from 'https://web.test/x.js'")
        file("site/m/b.js", "import {a} from \"./a.js\"")
        val page = page("<script type=importmap>{\"imports\":{\"lib\":\"./m/b.js\"}}</script><script type=module>import {a} from './m/a.js'</script>")
        val a = held("text/javascript", "import {b} from 'file:///page-text/site/m/b.js'; import x from 'https://web.test/x.js'")
        val b = held("text/javascript", "import {a} from \"file:///page-text/site/m/a.js\"")
        assertContains(page, "\"file:///page-text/site/m/a.js\":\"$a\"")
        assertContains(page, "\"file:///page-text/site/m/b.js\":\"$b\"")
        assertContains(page, "\"lib\":\"$b\"")
        assertEquals(1, Regex("importmap").findAll(page).count())
    }

    @Test
    fun thePersonsOtherFilesStayOut() = runTest {
        file("site/.env", "secret")
        file("site/notes.txt", "secret")
        file("site/data.json", "secret")
        file("shared/out.png", "secret")
        file("site/in.png", "in")
        val secret = Base64.encode("secret".encodeToByteArray())
        val names = listOf(".env", "notes.txt", "data.json", "../shared/out.png", "%2e%2e/shared/out.png", "..%2fshared/out.png", "..%5cshared%5cout.png", "/page-text/shared/out.png", "file:///page-text/shared/out.png")
        val page = page(names.joinToString("") { "<img src=\"$it\"><script src=\"$it\"></script><link rel=stylesheet href=\"$it\"><i style=\"background:url($it)\"></i>" } + "<img src=in.png>", within = directory.resolve("site"))
        assertFalse(secret in page, page)
        assertContains(page, held("image/png", "in"))
    }
}
