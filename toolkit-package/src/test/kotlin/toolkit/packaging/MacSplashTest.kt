package toolkit.packaging

import org.junit.Assume
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A Mac app's bundle made to show its card as it starts: its program the front, jpackage's launcher beside it with Java's
 * splash and without, the card's pictures where the splash option names them, and the options that show no card listed.
 */
class MacSplashTest {
    private val scratch = createTempDirectory("mac-splash")

    @AfterTest
    fun clean() {
        Files.walk(scratch).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) } }
    }

    /** A bundle as jpackage leaves it on a Mac; jpackage makes Mac bundles only on a Mac, so only where files have POSIX permissions. */
    private fun bundle(): Path {
        Assume.assumeTrue("Mac bundles are made only where files have POSIX permissions", "posix" in FileSystems.getDefault().supportedFileAttributeViews())
        val bundle = scratch.resolve("in/notes.app")
        val contents = bundle.resolve("Contents")
        Files.createDirectories(contents.resolve("MacOS"))
        Files.createDirectories(contents.resolve("app"))
        Files.writeString(contents.resolve("Info.plist"), "<plist/>")
        val launcher = Files.writeString(contents.resolve("MacOS/notes"), "jpackage's launcher")
        Files.setPosixFilePermissions(launcher, PosixFilePermissions.fromString("rwxr-xr-x"))
        Files.writeString(contents.resolve("app/notes.cfg"), "[Application]\napp.mainclass=notes.Main\n\n[JavaOptions]\njava-options=-Xss2m\n")
        return bundle
    }

    private fun splash(): Path {
        val directory = Files.createDirectories(scratch.resolve("splash"))
        for (percent in listOf(100, 150, 200)) for (suffix in listOf("", "-full", "-half")) Files.writeString(directory.resolve("card-$percent$suffix.png"), "$percent$suffix")
        Files.write(
            directory.resolve("splash.txt"),
            listOf("card 480 300", "quiet --smoke", "quiet --register-files", "off-screen --off-screen") +
                listOf(100, 150, 200).map { "image $it ${480 * it / 100} ${300 * it / 100} 1 2 4 3 card-$it.png card-$it-full.png card-$it-half.png" },
        )
        return directory
    }

    @Test
    fun theBundlesProgramIsTheFrontBeforeJpackagesLauncherWithTheSplashAndWithout() {
        val out = scratch.resolve("single/notes.app")
        val signed = mutableListOf<Path>()
        val why = MacSplash.write(bundle(), "Contents/MacOS/notes", out, splash(), { signed.add(it); null }, front = byteArrayOf(1, 2, 3))
        assertEquals(null, why)
        assertEquals(listOf(scratch.resolve("single/notes.app.partial")), signed, "signed again before it takes its place")
        val contents = out.resolve("Contents")
        assertContentEquals(byteArrayOf(1, 2, 3), Files.readAllBytes(contents.resolve("MacOS/notes")))
        assertTrue(Files.isExecutable(contents.resolve("MacOS/notes")))
        for (launcher in listOf("notes-splash", "notes-plain")) {
            assertEquals("jpackage's launcher", Files.readString(contents.resolve("MacOS/$launcher")))
            assertTrue(Files.isExecutable(contents.resolve("MacOS/$launcher")), launcher)
        }
        assertFalse(contents.resolve("app/notes.cfg").exists(), "each launcher finds its settings by its own name")
        assertEquals(
            listOf("[Application]", "app.mainclass=notes.Main", "", "[JavaOptions]", "java-options=-Xss2m", "java-options=-splash:\$APPDIR/splash.png"),
            Files.readAllLines(contents.resolve("app/notes-splash.cfg")),
        )
        assertFalse(Files.readString(contents.resolve("app/notes-plain.cfg")).contains("-splash"))
        assertEquals("100", Files.readString(contents.resolve("app/splash.png")), "the card with its bar empty, at scale 1")
        assertEquals("200", Files.readString(contents.resolve("app/splash@2x.png")), "and at 2, for Retina screens")
        assertEquals(listOf("--smoke", "--register-files", "--off-screen"), Files.readAllLines(contents.resolve("app/${MacSplash.QUIET}")))
        assertEquals("jpackage's launcher", Files.readString(scratch.resolve("in/notes.app/Contents/MacOS/notes")), "the bundle it was made from is left as it was")
    }

    @Test
    fun aBundleThatCannotBeSignedAgainIsNotPutInPlace() {
        val out = scratch.resolve("single/notes.app")
        Files.createDirectories(out.resolve("Contents"))
        Files.writeString(out.resolve("Contents/old"), "the one before")
        val why = MacSplash.write(bundle(), "Contents/MacOS/notes", out, splash(), { "codesign failed" }, front = byteArrayOf(1))
        assertEquals("codesign failed", why)
        assertEquals("the one before", Files.readString(out.resolve("Contents/old")))
        assertFalse(scratch.resolve("single/notes.app.partial").exists())
    }

    @Test
    fun theFrontForEachMacIsBuilt() {
        // The host's on a Mac, Apple silicon's on every other host, so each checks that it compiles.
        val platform = if (System.getProperty("os.name").startsWith("Mac")) {
            "macos-" + if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "aarch64" else "x86_64"
        } else "macos-aarch64"
        val front = MacSplash::class.java.classLoader.getResourceAsStream(MacSplash.front(platform))?.use { it.readBytes() }
        assertTrue(front != null && front.size > 4, "the front for $platform rides on the class path")
        // A 64-bit Mach-O program: MH_MAGIC_64, little-endian.
        assertContentEquals(byteArrayOf(0xcf.toByte(), 0xfa.toByte(), 0xed.toByte(), 0xfe.toByte()), front.copyOf(4))
    }
}
