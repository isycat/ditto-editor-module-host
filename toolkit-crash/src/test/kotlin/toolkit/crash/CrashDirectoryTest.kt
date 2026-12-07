package toolkit.crash

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import toolkit.files.Product

class CrashDirectoryTest {
    /** [block] with the system properties [values] set (null clears one), each put back after. */
    private fun <T> with(vararg values: Pair<String, String?>, block: () -> T): T {
        val before = values.map { (key, _) -> key to System.getProperty(key) }
        values.forEach { (key, value) -> if (value == null) System.clearProperty(key) else System.setProperty(key, value) }
        try {
            return block()
        } finally {
            before.forEach { (key, value) -> if (value == null) System.clearProperty(key) else System.setProperty(key, value) }
        }
    }

    @Test
    fun anInstalledAppReportsIntoItsAppsDirectory() {
        val apps = Path.of("/somewhere/apps").toAbsolutePath()
        assertEquals(apps.resolve("crashes/editor"), with(Product.PROPERTY to "acme", "toolkit.crash.directory" to null, "acme.apps" to apps.toString()) { Crashes.defaultDirectory("editor") })
    }

    @Test
    fun aRunFromNoInstallReportsIntoTheProductsDirectoryNeverTheTemporaryDirectory() {
        val home = Path.of("/somewhere/home/.acme")
        val directory = with(Product.PROPERTY to "acme", "toolkit.crash.directory" to null, "acme.apps" to null, "acme.preferences.home" to home.toString()) { Crashes.defaultDirectory("acme-ide") }
        assertEquals(home.resolve("crashes/acme-ide"), directory)
    }
}
