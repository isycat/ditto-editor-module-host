package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull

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
}
