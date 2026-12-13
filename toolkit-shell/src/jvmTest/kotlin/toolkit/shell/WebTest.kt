package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The web read natively, from the toolkit's own Maven repository (https, a redirect from http) and a page it has not. */
class WebTest {
    private val metadata = "https://repo.isycat.com/com/isycat/toolkit-shell/maven-metadata.xml"

    @Test
    fun aPageIsReadWholeAndOneThatIsNotThereIsNot() {
        val read = assertNotNull(Web.get(metadata), "read $metadata")
        assertTrue("<artifactId>toolkit-shell</artifactId>" in read.decodeToString(), read.decodeToString().take(200))
        assertNull(Web.get("https://repo.isycat.com/com/isycat/toolkit-shell/no-such-file.xml"))
        assertNull(Web.get("https://no-such-host.invalid/"))
    }
}
