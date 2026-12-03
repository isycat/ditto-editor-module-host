package toolkit.crash

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import toolkit.files.Product

class CrashFolderTest {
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
    fun anInstalledAppReportsIntoItsAppsFolder() {
        val apps = Path.of("/somewhere/apps").toAbsolutePath()
        assertEquals(apps.resolve("crashes/editor"), with(Product.PROPERTY to "acme", "toolkit.crash.folder" to null, "acme.apps" to apps.toString()) { Crashes.defaultFolder("editor") })
    }

    @Test
    fun aRunFromNoInstallReportsIntoTheProductsFolderNeverTheTemporaryFolder() {
        val home = Path.of("/somewhere/home/.acme")
        val folder = with(Product.PROPERTY to "acme", "toolkit.crash.folder" to null, "acme.apps" to null, "acme.preferences.home" to home.toString()) { Crashes.defaultFolder("acme-ide") }
        assertEquals(home.resolve("crashes/acme-ide"), folder)
    }
}
