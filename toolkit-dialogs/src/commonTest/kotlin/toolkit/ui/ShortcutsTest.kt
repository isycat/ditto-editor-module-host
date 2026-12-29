package toolkit.ui

import com.isycat.compose.ditto.FileBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.shown
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs [command] by the system's shell, and gives what it ended with. */
internal expect fun ran(command: String): Int

/** Which system the test runs on: `windows`, `macos` or `linux`. */
internal expect val system: String

/**
 * Shortcuts in the picker, made by the systems themselves: Windows' own shell writes the `.lnk`s and macOS's Foundation the
 * aliases, as the Explorer and the Finder do. Linux has links alone, which each system's file calls follow.
 */
class ShortcutsTest {
    private val root: FilePath = Disk.temporaryDirectory("sample-shortcuts")
    private val far = root.resolve("far/Größe 2")
    private val near = root.resolve("near")
    private val disk = PickerDisk(io = Dispatchers.Unconfined)

    init {
        Disk.makeDirectories(far.resolve("jigs"))
        Disk.makeDirectories(near)
        Disk.write(far.resolve("clamp.step"), ByteArray(5000))
    }

    @AfterTest
    fun cleanUp() = delete(root)

    private fun delete(path: FilePath) {
        val directory = Disk.stat(path)?.kind == FileKind.DIRECTORY
        if (directory) Disk.list(path).forEach { delete(it.path) }
        Disk.delete(path)
    }

    /** Has the system make shortcuts [from] each name in [near] to a target. */
    private fun make(from: List<Pair<String, FilePath>>) {
        val ended = when (system) {
            "windows" -> powershell(
                "\$ErrorActionPreference = 'Stop'; \$shell = New-Object -ComObject WScript.Shell; " +
                    from.joinToString("; ") { (name, to) -> "\$s = \$shell.CreateShortcut('${near.resolve(name).shown}'); \$s.TargetPath = '${to.shown}'; \$s.Save()" },
            )
            "macos" -> {
                val script = root.resolve("make.js")
                Disk.write(
                    script,
                    ("ObjC.import('Foundation');\n" + from.joinToString("\n") { (name, to) ->
                        "var data = $.NSURL.fileURLWithPath('${to.text}').bookmarkDataWithOptionsIncludingResourceValuesForKeysRelativeToURLError(1 << 10, $(), $(), null);\n" +
                            "if (!$.NSURL.writeBookmarkDataToURLOptionsError(data, $.NSURL.fileURLWithPath('${near.resolve(name).text}'), 1 << 10, null)) throw 'not written';"
                    }).encodeToByteArray(),
                )
                ran("osascript -l JavaScript '${script.text}'")
            }
            else -> error("no shortcuts here")
        }
        assertEquals(0, ended, "the system makes them")
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun powershell(script: String): Int {
        // Encoded, so that no shell on the way reads its letters another way.
        val bytes = ByteArray(script.length * 2) { (script[it / 2].code shr (8 * (it % 2))).toByte() }
        return ran("powershell -NoProfile -NonInteractive -EncodedCommand ${Base64.encode(bytes)}")
    }

    private fun assertSame(expected: FilePath, actual: String?) = assertTrue(Disk.sameFile(expected, FilePath.of(assertNotNull(actual))), "$expected and $actual")

    @Test
    fun theSystemsOwnShortcutsLeadToTheirTargets() = runTest {
        if (system == "linux") return@runTest
        val ending = if (system == "windows") ".lnk" else ""
        Disk.write(far.resolve("gone.step"), byteArrayOf(1))
        Disk.makeDirectories(far.resolve("gone jigs"))
        make(
            listOf("jigs" to "jigs", "clamp" to "clamp.step", "gone" to "gone.step", "gone jigs" to "gone jigs").map { (name, to) -> "$name$ending" to far.resolve(to) },
        )
        Disk.delete(far.resolve("gone.step"))
        Disk.delete(far.resolve("gone jigs"))

        val rows = disk.list(near.shown).associateBy { it.name }
        assertEquals(setOf("jigs", "clamp", "gone", "gone jigs"), rows.keys)
        assertEquals(setOf("jigs", "gone jigs"), rows.values.filter { it.directory }.map { it.name }.toSet())
        assertSame(far.resolve("jigs"), rows.getValue("jigs").target)
        assertSame(far.resolve("clamp.step"), rows.getValue("clamp").target)
        assertNull(rows.getValue("clamp").size)
        assertTrue(rows.getValue("gone").target.orEmpty().endsWith("gone.step"))
        assertNull(disk.entry(rows.getValue("gone").target!!))
        assertSame(far.resolve("jigs"), disk.entry(near.resolve("jigs$ending").shown)?.target)

        // Renamed, it keeps its ending, which is not shown.
        assertEquals(near.resolve("vices$ending").shown, disk.rename(near.resolve("jigs$ending").shown, "vices"))
        assertEquals(near.resolve("vices$ending").shown, disk.rename(near.resolve("vices$ending").shown, "vices"))
        assertSame(far.resolve("jigs"), disk.list(near.shown).single { it.name == "vices" }.target)
    }

    @Test
    fun aPathByVariablesIsReadByThem() = runTest {
        if (system != "windows") return@runTest
        make(listOf("system.lnk" to FilePath.of("%windir%\\System32"), "drive.lnk" to FilePath.of("C:\\")))
        val rows = disk.list(near.shown).associateBy { it.name }
        assertSame(FilePath.of("C:\\Windows\\System32"), rows.getValue("system").target)
        assertTrue(rows.getValue("system").directory)
        assertEquals("C:\\", rows.getValue("drive").target)
        assertTrue(rows.getValue("drive").directory)
    }

    @Test
    fun aLinkIsWhatItLeadsTo() = runTest {
        // Windows lets only some people make them.
        if (system == "windows") return@runTest
        assertEquals(0, ran("ln -s '${far.resolve("jigs").text}' '${near.resolve("jigs").text}' && ln -s '${far.resolve("clamp.step").text}' '${near.resolve("clamp.step").text}' && ln -s nowhere '${near.resolve("lost").text}'"))
        val rows = disk.list(near.shown).associateBy { it.name }
        assertEquals(setOf("jigs", "clamp.step", "lost"), rows.keys)
        assertTrue(rows.getValue("jigs").directory)
        assertEquals(5000L, rows.getValue("clamp.step").size)
        assertTrue(rows.values.all { it.target == null })
        val browser = FileBrowser(disk, near.shown)
        browser.go(rows.getValue("jigs").path)
        assertEquals(near.resolve("jigs").shown, browser.directory)
        assertTrue(disk.list(browser.directory).isEmpty())
    }

    @Test
    fun aBrokenShortcutIsAFileLikeAnyOther() = runTest {
        for ((name, bytes) in listOf("empty.lnk" to ByteArray(0), "words.lnk" to "not a link".encodeToByteArray(), "cut.lnk" to linkTo("C:\\Games").copyOf(90))) {
            Disk.write(near.resolve(name), bytes)
        }
        val rows = disk.list(near.shown)
        assertEquals(setOf("empty.lnk", "words.lnk", "cut.lnk"), rows.map { it.name }.toSet())
        assertTrue(rows.none { it.directory || it.target != null })
    }

    @Test
    fun aShortcutToAShortcutLeadsToTheEndAndNeverGoesRound() = runTest {
        if (system != "windows") return@runTest
        fun link(name: String, to: FilePath, attributes: Int = 0x20) = Disk.write(near.resolve(name), linkTo(to.shown, attributes))
        // Letters every code page has.
        val end = root.resolve("end").also(Disk::makeDirectories)
        link("first.lnk", near.resolve("second.lnk"))
        link("second.lnk", end, 0x10)
        link("round.lnk", near.resolve("about.lnk"))
        link("about.lnk", near.resolve("round.lnk"))
        val rows = disk.list(near.shown).associateBy { it.name }
        assertEquals(end.shown, rows.getValue("first").target)
        assertTrue(rows.getValue("first").directory)
        assertNull(rows.getValue("round.lnk").target)
    }

    @Test
    fun aLinksBytesAreRead() {
        val at = near.resolve("games.lnk")
        assertEquals(FilePath.of("C:\\Games"), Shortcuts.link(linkTo("C:\\Games"), at)?.target)
        assertEquals(true, Shortcuts.link(linkTo("C:\\Games"), at)?.directory)
        assertEquals(false, Shortcuts.link(linkTo("C:\\Games\\a.step", attributes = 0x20), at)?.directory)
    }

    /** The least of a link: its head, and the path in its LinkInfo. */
    private fun linkTo(path: String, attributes: Int = 0x10): ByteArray {
        fun int(value: Int) = ByteArray(4) { (value shr (8 * it)).toByte() }
        val head = int(0x4C) + byteArrayOf(1, 0x14, 2, 0, 0, 0, 0, 0, 0xC0.toByte(), 0, 0, 0, 0, 0, 0, 0x46) + int(0x2) + int(attributes) + ByteArray(48)
        val text = path.encodeToByteArray() + 0
        // Its size, its head's, that it has a path on a drive, no volume, where the path is, no share, and the path's empty rest.
        return head + int(28 + text.size + 1) + int(28) + int(1) + int(0) + int(28) + int(0) + int(28 + text.size) + text + 0 + int(0)
    }
}
