package toolkit.files

import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Large files go in the install's apps directory, small ones to the product's directory in the person's home: never the system's application data directories. */
class InstallTest {
    private val saved = listOf(Product.PROPERTY, Product.COMPANY_PROPERTY, "acme.apps", "acme.preferences.home").associateWith { System.getProperty(it) }

    @BeforeTest
    fun name() = Product.start("acme", "acme-works")

    @AfterTest
    fun restore() {
        for ((key, value) in saved) if (value == null) System.clearProperty(key) else System.setProperty(key, value)
    }

    @Test
    fun anInstalledAppKeepsItsCachesInTheAppsDirectoryBesideIt() {
        val apps = Path.of(System.getProperty("java.io.tmpdir"), "library", "apps").toAbsolutePath()
        assertEquals("acme.apps", Install.property)
        System.setProperty(Install.property, apps.resolve("acme-ide-0123").resolve("..").toString())
        assertEquals(apps, Install.apps())
        assertEquals(apps.resolve("cache").resolve("downloads"), Install.cache("downloads"))
    }

    @Test
    fun aRunFromNoInstallKeepsThemInTheTestsDirectoryOrTheTemporaryDirectory() {
        System.clearProperty(Install.property)
        assertNull(Install.apps())
        System.setProperty(Product.homeProperty, Path.of("scratch", "home").toString())
        assertEquals(Path.of("scratch", "home", "cache", "game-builds"), Install.cache("game-builds"))
        System.clearProperty(Product.homeProperty)
        // Windows' own temporary directory is one of application data.
        val made = if (windowsPaths) Path.of(System.getProperty("user.home"), ".acme", "cache") else Path.of(System.getProperty("java.io.tmpdir"), "acme")
        assertEquals(made.resolve("game-builds"), Install.cache("game-builds"))
    }

    @Test
    fun thePersonsOwnFilesAreInTheProductsDirectoryInTheirHome() {
        System.clearProperty(Product.homeProperty)
        val own = Path.of(System.getProperty("user.home"), ".acme")
        assertEquals(own, Preferences.home())
        assertNull(Product.givenHome())
        System.setProperty(Product.homeProperty, own.toString())
        assertNull(Product.givenHome(), "naming the person's own gives none")
        System.setProperty(Product.homeProperty, Path.of("scratch", "home").toString())
        assertEquals(Path.of("scratch", "home"), Product.givenHome())
    }

    @Test
    fun aRunNamesItsProduct() {
        assertFailsWith<IllegalArgumentException> { Product.start("Acme", "acme-works") }
        System.clearProperty(Product.PROPERTY)
        assertFailsWith<IllegalStateException> { Product.id }
    }
}
