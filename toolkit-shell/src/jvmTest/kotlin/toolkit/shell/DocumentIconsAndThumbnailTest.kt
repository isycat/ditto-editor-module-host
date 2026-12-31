package toolkit.shell

import toolkit.files.filePath
import java.awt.Color
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DocumentIconsAndThumbnailTest {
    private val scratch: Path = Files.createTempDirectory("ditto-doc-thumb-test")

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    private fun sampleMark(): BufferedImage = BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB).also { img ->
        val g = img.createGraphics()
        try {
            g.color = Color(0x9E, 0x7A, 0xFF)
            g.fillOval(24, 24, 80, 80)
        } finally {
            g.dispose()
        }
    }

    @Test
    fun documentIconsRenderLightFoldedPageAndWriteAllFormats() {
        val mark = sampleMark()
        for (size in listOf(16, 32, 128, 256)) {
            val rendered = DocumentIcons.render(mark, size)
            assertEquals(size, rendered.width)
            assertEquals(size, rendered.height)
            // Outer left margin outside the 0.80 aspect page must remain transparent.
            assertEquals(0, (rendered.getRGB(0, size / 2) ushr 24) and 0xFF, "transparent outside page at $size")
            // Top-left inside page body should be light paper (high luminance).
            val paper = Color(rendered.getRGB((size * 0.25).toInt(), (size * 0.15).toInt()), true)
            assertTrue(paper.alpha > 200 && paper.red > 200 && paper.green > 200 && paper.blue > 200, "light paper at $size: $paper")
            // Center of page should contain our purple mark.
            val center = Color(rendered.getRGB(size / 2, (size * 0.56).toInt()), true)
            assertTrue(center.blue > center.green, "mark visible at center ($size): $center")
        }

        val out = scratch.resolve("icons")
        DocumentIcons.writeAll(mark, out, "sample")
        val ico = Files.readAllBytes(out.resolve("sample-doc.ico"))
        val icns = Files.readAllBytes(out.resolve("sample-doc.icns"))
        val png = Files.readAllBytes(out.resolve("sample-doc.png"))
        assertTrue(ico.size > 100 && ico[0] == 0.toByte() && ico[2] == 1.toByte(), "valid ICO header")
        assertTrue(icns.size > 100 && String(icns, 0, 4) == "icns", "valid ICNS header")
        assertTrue(png.size > 100 && png[1] == 'P'.code.toByte() && png[2] == 'N'.code.toByte(), "valid PNG header")
    }

    @Test
    fun thumbnailCacheStoresDeterministicEntry() {
        val doc = scratch.resolve("part.dittocad").also { it.writeText("part: true\n") }
        val cacheDir = scratch.resolve("cache")
        val png = DocumentIcons.png(sampleMark(), 64)
        val stored = ThumbnailCache.put(doc, png, cacheDir = cacheDir)
        assertNotNull(stored)
        assertTrue(stored.exists())
        assertEquals(stored, ThumbnailCache.entryFor(doc, cacheDir = cacheDir))
    }

    private class MemoryRegistry : Registry {
        val values = HashMap<Pair<String, String?>, String>()
        override fun read(key: String, name: String?) = values[key.lowercase() to name]
        override fun chosen(extension: String): String? = null
        override fun write(values: List<RegistryValue>) {
            for (v in values) this.values[v.key.lowercase() to v.name] = v.data
        }
    }

    @Test
    fun windowsUsesDocumentIconAndRegistersThumbnailerOnlyWhenRequested() {
        val dir = scratch.resolve("app").also { it.createDirectories() }
        val launcher = dir.resolve("dittoCAD.exe").also { it.writeBytes(byteArrayOf(0)) }
        val docIcon = dir.resolve("dittoCAD-doc.ico").also { it.writeBytes(DocumentIcons.ico(sampleMark())) }
        val fakeDll = scratch.resolve("toolkit-thumbnailer.dll").also { it.writeBytes(byteArrayOf(1)) }

        val cadApp = object : FileOpener {
            override val id = "dittocad"
            override val name = "dittoCAD"
            override val fileTypes = listOf(
                FileType("dittocad", "dittoCAD document", "application/x-dittocad", "com.isycat.dittocad.document", declares = true, thumbnail = true),
            )
        }
        val codeApp = object : FileOpener {
            override val id = "ide"
            override val name = "dittoCODE"
            override val takesDefault = false
            override val fileTypes = listOf(
                FileType("kt", "Kotlin source", "text/x-kotlin", "org.jetbrains.kotlin", declares = false, thumbnail = false),
            )
        }

        val reg = MemoryRegistry()
        val win = WindowsAssociations(reg, changed = {}, thumbnailerDll = { fakeDll })
        win.ensure(cadApp, launcher)

        val progId = WindowsAssociations.progId(cadApp, cadApp.fileTypes.single())
        assertEquals("\"$docIcon\",0", reg.read("$progId\\DefaultIcon"))
        assertEquals("\"$launcher\" --thumbnail \"%1\" \"%2\" %3", reg.read("$progId\\ThumbnailCommand"))
        assertEquals(WindowsAssociations.THUMBNAIL_CLSID, reg.read(".dittocad\\ShellEx\\${WindowsAssociations.THUMBNAIL_SHELLEX}"))
        assertEquals(fakeDll.toString(), reg.read("CLSID\\${WindowsAssociations.THUMBNAIL_CLSID}\\InprocServer32"))
        assertEquals("Apartment", reg.read("CLSID\\${WindowsAssociations.THUMBNAIL_CLSID}\\InprocServer32", "ThreadingModel"))
        assertTrue(win.ensure(cadApp, launcher).isEmpty(), "idempotent second call")

        // dittoCODE (thumbnail = false) gets document icon on its ProgId but NO ShellEx thumbnail handler.
        val regCode = MemoryRegistry()
        val winCode = WindowsAssociations(regCode, changed = {}, thumbnailerDll = { fakeDll })
        winCode.ensure(codeApp, launcher)
        assertNull(regCode.read(".kt\\ShellEx\\${WindowsAssociations.THUMBNAIL_SHELLEX}"))
        assertNull(regCode.read("CLSID\\${WindowsAssociations.THUMBNAIL_CLSID}\\InprocServer32"))
    }

    @Test
    fun aSingleFilesDocumentIconIsKeptWhereANewVersionLeavesIt() {
        val launcher = scratch.resolve("sample (1).exe").also { it.writeBytes(byteArrayOf(0)) }
        fun version(number: Byte) = scratch.resolve("apps/sample-$number").also { it.createDirectories(); it.resolve("document-icon.ico").writeBytes(byteArrayOf(number)) }
        val app = object : FileOpener {
            override val id = "sample"
            override val name = "Sample"
            override val fileTypes = listOf(FileType("sample", "Sample document", "application/x-sample", "com.example.sample"), FileType("sample2", "Sample document", "application/x-sample", "com.example.sample2"))
        }
        val place = scratch.resolve(".ditto/icons/sample-doc.ico")
        val registry = MemoryRegistry()
        var told = 0
        fun windows(program: Path) = WindowsAssociations(registry, thumbnailerDll = { null }, changed = { told++ }).also {
            it.program = { program.filePath }
            it.iconPlace = { place.filePath }
        }
        fun icons() = app.fileTypes.map { registry.read("${WindowsAssociations.progId(app, it)}\\DefaultIcon") }

        // Never made the opener of its files, it writes nothing.
        windows(version(1)).refreshIcon(app, launcher)
        assertFalse(place.exists())
        assertEquals(listOf(null, null), icons())

        // Made it by an earlier host, with the launcher's icon: put right with no second yes.
        val earlier = WindowsAssociations(registry, thumbnailerDll = { null }, changed = {}).also { it.program = { null } }
        earlier.ensure(app, launcher)
        assertEquals(List(2) { "\"$launcher\",0" }, icons())
        val windows = windows(version(1))
        windows.refreshIcon(app, launcher)
        assertEquals(List(2) { "\"$place\",0" }, icons())
        assertEquals(1, told)
        assertTrue(windows.associated(app, launcher))
        windows.refreshIcon(app, launcher)
        assertEquals(1, told, "nothing left to put right")

        // The next version's icon takes its place, and the offer is not made again.
        val next = windows(version(2))
        assertTrue(next.associated(app, launcher))
        next.refreshIcon(app, launcher)
        assertEquals(2, Files.readAllBytes(place).single())
        assertEquals(2, told)

        // An icon the person chose stays.
        registry.write(app.fileTypes.map { RegistryValue("${WindowsAssociations.progId(app, it)}\\DefaultIcon", null, "D:\\mine.ico") })
        next.refreshIcon(app, launcher)
        assertEquals(List(2) { "D:\\mine.ico" }, icons())
    }

    @Test
    fun aSingleFileAskedForTheFirstTimeShowsItsDocumentIcon() {
        val launcher = scratch.resolve("sample.exe").also { it.writeBytes(byteArrayOf(0)) }
        val program = scratch.resolve("apps/sample-1").also { it.createDirectories(); it.resolve("sample-doc.ico").writeBytes(byteArrayOf(1)) }
        val app = object : FileOpener {
            override val id = "sample"
            override val name = "Sample"
            override val fileTypes = listOf(FileType("sample", "Sample document", "application/x-sample", "com.example.sample"))
        }
        val place = scratch.resolve(".ditto/icons/sample-doc.ico")
        val registry = MemoryRegistry()
        val windows = WindowsAssociations(registry, thumbnailerDll = { null }, changed = {})
        windows.program = { program.filePath }
        windows.iconPlace = { place.filePath }
        windows.ensure(app, launcher)
        assertEquals("\"$place\",0", registry.read("${WindowsAssociations.progId(app, app.fileTypes.single())}\\DefaultIcon"))
        assertTrue(place.exists())
        assertTrue(windows.associated(app, launcher))
    }

    @Test
    fun aThumbnailerInApplicationDataIsRegisteredAnewAndTheOfferNeedsNoSecondYes() {
        val local = scratch.resolve("AppData/Local")
        val old = local.resolve("ditto/shell/toolkit-thumbnailer.dll").also { it.parent.createDirectories(); it.writeBytes(byteArrayOf(1)) }
        val key = "CLSID\\${WindowsAssociations.THUMBNAIL_CLSID}\\InprocServer32"
        val registry = MemoryRegistry()
        registry.write(listOf(RegistryValue(key, null, old.toString())))
        var told = 0
        val windows = WindowsAssociations(registry, changed = { told++ })
        windows.leaveAppData(local, scratch.resolve(".ditto").filePath)
        assertEquals(scratch.resolve(".ditto/shell/toolkit-thumbnailer.dll"), Path.of(registry.read(key)!!.replace('\\', '/')))
        assertEquals(1, told)
        assertFalse(local.resolve("ditto").exists())
        windows.leaveAppData(local, scratch.resolve(".ditto").filePath)
        assertEquals(1, told)
    }

    @Test
    fun linuxInstallsDocumentMimeIconsAndThumbnailerEntry() {
        val data = scratch.resolve("share")
        val appDir = scratch.resolve("ditto3D").also { it.createDirectories() }
        val launcher = appDir.resolve("ditto3D").also { it.writeBytes(byteArrayOf(0)) }
        val docPng = appDir.resolve("ditto3D-doc.png")
        ImageIO.write(DocumentIcons.render(sampleMark(), 256), "png", docPng.toFile())
        val fakeHelper = scratch.resolve("toolkit-thumbnailer").also { it.writeBytes(byteArrayOf(0)) }

        val ran = ArrayList<List<String>>()
        val defaults = HashMap<String, String>()
        val runner = CommandRunner { cmd ->
            ran += cmd
            when {
                cmd.take(3) == listOf("xdg-mime", "query", "default") ->
                    CommandResult(0, (defaults[cmd[3]] ?: "") + "\n")
                cmd.take(2) == listOf("xdg-mime", "default") -> {
                    defaults[cmd[3]] = cmd[2]
                    CommandResult(0, "")
                }
                else -> CommandResult(0, "")
            }
        }

        val app3d = object : FileOpener {
            override val id = "ditto3d"
            override val name = "ditto3D"
            override val fileTypes = listOf(
                FileType("ditto3d", "ditto3D scene", "application/x-ditto3d", "com.isycat.ditto3d.scene", declares = true, thumbnail = true),
            )
        }

        val linux = LinuxAssociations(data, runner, thumbnailerHelper = { fakeHelper })
        val changes = linux.ensure(app3d, launcher)
        assertTrue(changes.isNotEmpty())
        assertTrue(data.resolve("icons/hicolor/16x16/mimetypes/${LinuxAssociations.documentIconName(app3d)}.png").exists())
        assertTrue(data.resolve("icons/hicolor/256x256/mimetypes/${LinuxAssociations.documentIconName(app3d)}.png").exists())
        val mimeXml = data.resolve("mime/packages/${toolkit.files.Product.id}-ditto3d.xml").readText()
        assertTrue("<icon name=\"${LinuxAssociations.documentIconName(app3d)}\"/>" in mimeXml, mimeXml)
        val thumbFile = data.resolve("thumbnailers/${LinuxAssociations.thumbnailerEntry(app3d)}")
        assertTrue(thumbFile.exists())
        val thumbText = thumbFile.readText()
        assertTrue("MimeType=application/x-ditto3d;" in thumbText, thumbText)
        assertTrue("%i %o %s" in thumbText, thumbText)
        assertTrue(ran.any { it.firstOrNull() == "gtk-update-icon-cache" })
        assertTrue(linux.associated(app3d, launcher))
        assertFalse(linux.ensure(app3d, launcher).isNotEmpty())
    }

    @Test
    fun macRegistersBundledQuickLookAppex() {
        val bundle = scratch.resolve("dittoCAD.app")
        val launcher = bundle.resolve("Contents/MacOS/dittoCAD").also { it.parent.createDirectories(); it.writeBytes(byteArrayOf(0)) }
        bundle.resolve("Contents/Info.plist").writeText("<plist/>")
        val appex = bundle.resolve("Contents/PlugIns/dittoCADThumbnailer.appex").also { it.createDirectories() }

        val ran = ArrayList<List<String>>()
        val mac = MacAssociations(scratch.resolve("stamp")) { cmd ->
            ran += cmd
            CommandResult(0, "")
        }
        val out = mac.ensure(launcher)
        assertTrue(out.any { "LaunchServices" in it })
        assertTrue(out.any { "Quick Look" in it })
        assertTrue(ran.any { it == listOf(MacAssociations.PLUGINKIT, "-a", appex.toString()) })
    }
}
