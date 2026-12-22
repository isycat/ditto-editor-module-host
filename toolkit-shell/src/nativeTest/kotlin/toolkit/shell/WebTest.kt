package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull

/**
 * The web read natively, from a server in the test's own process: a page read whole, a redirect followed to it, a page it
 * has not, and a port nothing listens on.
 */
class WebTest {
    private fun timed(check: () -> Unit) {
        val from = kotlin.time.TimeSource.Monotonic.markNow()
        try { check() } finally { println("PROBE step ${from.elapsedNow()}") }
    }

    @Test
    fun aPageIsReadWholeAndOneThatIsNotThereIsNot() {
        val metadata = "<metadata><artifactId>toolkit-shell</artifactId></metadata>\n".repeat(200)
        LocalWeb(mapOf("/maven-metadata.xml" to Page(200, metadata), "/moved.xml" to Page(302, location = "/maven-metadata.xml"))).use { web ->
            timed { assertContentEquals(metadata.encodeToByteArray(), Web.get("${web.address}/maven-metadata.xml")) }
            timed { assertContentEquals(metadata.encodeToByteArray(), Web.get("${web.address}/moved.xml")) }
            timed { assertNull(Web.get("${web.address}/no-such-file.xml")) }
        }
        // Closed: nothing listens there now.
        val closed = LocalWeb(emptyMap()).use { it.address }
        timed { assertNull(Web.get("$closed/maven-metadata.xml", timeoutMillis = 5_000)) }
    }
}
