package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The web read natively, from a server in the test's own process: a page read whole, a redirect followed to it, a page it
 * has not, and a port nothing listens on.
 */
class WebTest {
    @Test
    fun aPageIsReadWholeAndOneThatIsNotThereIsNot() {
        val metadata = "<metadata><artifactId>toolkit-shell</artifactId></metadata>\n".repeat(200)
        LocalWeb(mapOf("/maven-metadata.xml" to Page(200, metadata), "/moved.xml" to Page(302, location = "/maven-metadata.xml"))).use { web ->
            assertContentEquals(metadata.encodeToByteArray(), Web.get("${web.address}/maven-metadata.xml"))
            assertContentEquals(metadata.encodeToByteArray(), Web.get("${web.address}/moved.xml"))
            assertContentEquals(metadata.encodeToByteArray().copyOfRange(100, 350), Web.part("${web.address}/maven-metadata.xml", 100, 250))
            assertContentEquals(metadata.encodeToByteArray().copyOfRange(100, 350), Web.part("${web.address}/moved.xml", 100, 250), "after a redirect")
            assertNull(Web.part("${web.address}/no-such-file.xml", 100, 250))
            assertNull(Web.get("${web.address}/no-such-file.xml"))
        }
        // Closed: nothing listens there now.
        val closed = LocalWeb(emptyMap()).use { it.address }
        assertNull(Web.get("$closed/maven-metadata.xml", timeoutMillis = 5_000))
    }

    @Test
    fun aRequestGoesAsItIsGivenAndARefusalIsAnAnswer() {
        LocalWeb(mapOf("/one" to Page(200, "done"))).use { web ->
            val patched = Web.send("PATCH", "${web.address}/one", mapOf("Content-Type" to "text/plain", "X-Kind" to "small"), "new".encodeToByteArray())
            assertEquals(200, patched?.status)
            assertEquals("done", patched?.body?.decodeToString())
            assertEquals("done", Web.send("DELETE", "${web.address}/one")?.body?.decodeToString())
            assertEquals("done", Web.post("${web.address}/one", "application/json", "{}".encodeToByteArray())?.body?.decodeToString())
            val refused = Web.send("GET", "${web.address}/two")
            assertEquals(404, refused?.status)
            assertEquals("not found", refused?.body?.decodeToString())
            val (patch, delete, post, get) = web.asked
            assertTrue(patch.startsWith("PATCH /one ") && patch.endsWith("\r\n\r\nnew") && "X-Kind: small" in patch, patch)
            assertTrue("Content-Type: text/plain" in patch, patch)
            assertTrue(delete.startsWith("DELETE /one "), delete)
            assertTrue(post.startsWith("POST /one ") && "Content-Type: application/json" in post && post.endsWith("{}"), post)
            assertTrue(get.startsWith("GET /two "), get)
        }
    }
}
