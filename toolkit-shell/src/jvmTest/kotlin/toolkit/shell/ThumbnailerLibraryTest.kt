package toolkit.shell

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import toolkit.files.filePath
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * toolkit-thumbnailer.dll as the host carries it: it keeps to the directory [WindowsThumbnailer] and [ThumbnailCache] name.
 * On Windows it is loaded and asked for previews as Explorer asks, the person's home a directory of the test's own.
 */
class ThumbnailerLibraryTest {
    private val scratch: Path = Files.createTempDirectory("sample-thumbnailer-library").toRealPath()
    private val windows = System.getProperty("os.name").startsWith("Windows")
    private val dll = assertNotNull(WindowsAssociations.thumbnailerBytes())

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    @Test
    fun itKeepsItsPreviewsWhereProgramsPutThem() {
        fun has(text: String) = String(dll, Charsets.ISO_8859_1).contains(String(text.toByteArray(Charsets.UTF_16LE), Charsets.ISO_8859_1))
        assertTrue(has("\\.ditto\\thumbnails"))
        assertFalse(has("APPDATA"), "the application data directories")
        assertTrue(WindowsThumbnailer.version(dll) >= 2)
        val home = Path.of("home")
        assertEquals(home.resolve(".ditto").resolve("thumbnails"), ThumbnailCache.directory("Windows 11", { "elsewhere" }, "home"))
        assertEquals(home.filePath.resolve(".ditto"), WindowsThumbnailer.directory(home.filePath))
    }

    @Test
    fun theOldestPreviewsGoOnceThereAreTooMany() {
        fun kept() = Files.list(scratch).use { files -> files.map { it.fileName.toString() }.sorted().toList() }
        val names = (0..9).map { "$it".repeat(64) + ".png" }
        for ((age, name) in names.withIndex()) {
            Files.write(scratch.resolve(name), ByteArray(100))
            Files.setLastModifiedTime(scratch.resolve(name), FileTime.fromMillis(1_000_000L + age))
        }
        Files.write(scratch.resolve("holiday.png"), ByteArray(5000))
        Files.write(scratch.resolve("thumb-1.tmp"), ByteArray(1))
        ThumbnailCache.prune(scratch, most = 1000)
        assertEquals(12, kept().size, "within bounds, nothing goes")
        ThumbnailCache.prune(scratch, most = 800, now = System.currentTimeMillis() + 2 * 24 * 60 * 60 * 1000)
        assertEquals(names.drop(4) + "holiday.png", kept())
    }

    @Test
    fun aLoadedLibraryGivesWayToANewerOne() {
        if (!windows) return
        val directory = scratch.resolve(".ditto").filePath
        val place = assertNotNull(WindowsThumbnailer.install(dll, directory = directory))
        val newer = "toolkit-thumbnailer version 99".toByteArray()
        val loaded = NativeLibrary.getInstance(place.text)
        try {
            WindowsThumbnailer.install(newer, directory = directory)
            assertContentEquals(newer, Files.readAllBytes(Path.of(place.text)))
        } finally {
            loaded.close()
        }
        WindowsThumbnailer.install("toolkit-thumbnailer version 100".toByteArray(), directory = directory)
        assertEquals(1, Files.list(scratch.resolve(".ditto/shell")).use { it.count() }, "the one set aside is gone")
    }

    @Test
    fun explorerIsGivenThePreviewAProgramPutThereAndTheLibraryKeepsWithinBounds() {
        // It writes a class of the test's own among the person's, so on no one's computer.
        if (!windows || System.getenv("CI") != "true") return
        val png = DocumentIcons.png(java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB), 64)
        val extension = ".sample-test-${java.util.UUID.randomUUID()}"
        val progId = "sample.test$extension"
        val document = scratch.resolve("part$extension").also { Files.writeString(it, "part") }
        val previews = ThumbnailCache.directory("Windows 11", userHome = scratch.toString())
        val home = System.getenv("USERPROFILE")
        val library = NativeLibrary.getInstance(Files.write(scratch.resolve(WindowsThumbnailer.FILE), dll).toString())
        val reg = Path.of(System.getenv("SystemRoot"), "System32", "reg.exe").toString()
        Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_APARTMENTTHREADED)
        try {
            assertTrue(Kernel32.INSTANCE.SetEnvironmentVariable("USERPROFILE", scratch.toString()))
            assertTrue(preview(library, document) != 0, "there is none yet, and nothing makes one")
            assertNotNull(ThumbnailCache.put(document, png, previews))
            assertEquals(0, preview(library, document), "the preview the program put there")

            // Another document's is made by the command its class names, and the oldest go to make room.
            val picture = Files.write(scratch.resolve("picture.png"), png)
            WindowsRegistry().write(
                listOf(
                    RegistryValue(extension, null, progId),
                    RegistryValue("$progId\\ThumbnailCommand", null, "cmd.exe /c copy /y \"$picture\" \"%2\""),
                ),
            )
            for (age in 0 until 66) {
                val file = Files.write(previews.resolve("%064x.png".format(age)), ByteArray(1024 * 1024))
                Files.setLastModifiedTime(file, FileTime.fromMillis(1_000_000_000L + age * 1000L))
            }
            Files.writeString(document, "another part")
            assertEquals(0, preview(library, document), "the preview the command made")
            assertTrue(Files.isRegularFile(assertNotNull(ThumbnailCache.entryFor(document, previews))))
            val left = (0 until 66).filter { Files.exists(previews.resolve("%064x.png".format(it))) }
            assertEquals((66 - left.size until 66).toList(), left, "the oldest went")
            assertTrue(left.size in 47..48, "$left")
        } finally {
            Kernel32.INSTANCE.SetEnvironmentVariable("USERPROFILE", home)
            Ole32.INSTANCE.CoUninitialize()
            for (key in listOf(extension, progId)) Commands.run(listOf(reg, "delete", "HKCU\\Software\\Classes\\$key", "/f"))
            library.close()
        }
    }

    /** Asks [library] for [document]'s preview through COM, as Explorer does: what GetThumbnail answers, 0 where there is one. */
    private fun preview(library: NativeLibrary, document: Path): Int {
        fun id(text: String) = Guid.GUID(text).also { it.write() }.pointer
        fun call(of: Pointer, method: Int, vararg arguments: Any?): Int =
            Function.getFunction(of.getPointer(0).getPointer(method * 8L)).invokeInt(arrayOf(of, *arguments))
        val made = PointerByReference()
        assertEquals(0, library.getFunction("DllGetClassObject").invokeInt(arrayOf(id(WindowsThumbnailer.CLSID), id("{00000001-0000-0000-C000-000000000046}"), made)))
        val factory = made.value
        assertEquals(0, call(factory, 3, null, id("{b7d14566-0509-4cce-a71f-0a554233bd9b}"), made))
        val file = made.value
        assertEquals(0, call(file, 3, WString(document.toString()), 0))
        assertEquals(0, call(file, 0, id(WindowsAssociations.THUMBNAIL_SHELLEX), made))
        val provider = made.value
        val bitmap = Memory(8).apply { clear() }
        val answer = call(provider, 3, 64, bitmap, IntByReference())
        bitmap.getPointer(0)?.let { Function.getFunction("gdi32", "DeleteObject").invokeInt(arrayOf(it)) }
        for (one in listOf(provider, file, factory)) call(one, 2)
        return answer
    }
}
