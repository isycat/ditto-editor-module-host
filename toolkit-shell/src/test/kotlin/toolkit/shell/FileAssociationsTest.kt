package toolkit.shell

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * An app made the opener of its files as each system asks, against stand-ins for the registry and the system's
 * programs, so the person's own computer is never changed by a test: what is written, that nothing is written again
 * once so, that what another program changed is put back, and that a person's choice of another opener is kept.
 */
class FileAssociationsTest {
    private val scratch: Path = Files.createTempDirectory("moonshine-associations")
    /** A program opening one kind of file, as the editor opens its projects. */
    private val editorFiles = object : FileOpener {
        override val id = "editor"
        override val name = "moonshine"
        override val fileTypes = listOf(FileType("moonshine", "moonshine project", "application/x-moonshine-project", "cat.isy.moonshine.project"))
    }

    private val app = object : FileOpener {
        override val id = "plants"
        override val name = "moonshine plants"
        override val fileTypes = listOf(FileType("msplant", "moonshine plant", "application/x-moonshine-plant", "cat.isy.moonshine.plant"))
    }

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    /** The registry in memory: values by key and name. */
    private class Memory : Registry {
        val values = HashMap<Pair<String, String?>, String>()
        var writes = 0
        val choices = HashMap<String, String>()
        override fun read(key: String, name: String?) = values[key.lowercase() to name]
        override fun chosen(extension: String) = choices[extension]
        override fun write(values: List<RegistryValue>) {
            writes++
            for (value in values) this.values[value.key.lowercase() to value.name] = value.data
        }
    }

    @Test
    fun windowsRegistersTheTypeUnderThePersonsClassesOnceAndPutsBackWhatChanged() {
        val registry = Memory()
        var told = 0
        val windows = WindowsAssociations(registry) { told++ }
        val launcher = Path.of("C:\\Program Files\\MoonshinePlants\\MoonshinePlants.exe")
        val first = windows.ensure(app, launcher)
        assertEquals(6, first.size, first.joinToString("\n"))
        assertEquals("moonshine.plants.msplant", registry.read(".msplant"))
        assertEquals("application/x-moonshine-plant", registry.read(".msplant", "Content Type"))
        assertEquals("", registry.read(".msplant\\OpenWithProgids", "moonshine.plants.msplant"))
        assertEquals("moonshine plant", registry.read("moonshine.plants.msplant"))
        assertEquals("\"C:\\Program Files\\MoonshinePlants\\MoonshinePlants.exe\",0", registry.read("moonshine.plants.msplant\\DefaultIcon"))
        assertEquals("\"C:\\Program Files\\MoonshinePlants\\MoonshinePlants.exe\" \"%1\"", registry.read("moonshine.plants.msplant\\shell\\open\\command"))
        assertEquals(1, told, "the shell is told once")

        assertTrue(windows.ensure(app, launcher).isEmpty(), "so already, nothing is written")
        assertEquals(1, registry.writes)
        assertEquals(1, told)

        registry.values[".msplant" to null] = "SomeOther.File"
        val moved = Path.of("D:\\Apps\\MoonshinePlants\\MoonshinePlants.exe")
        val again = windows.ensure(app, moved)
        assertEquals(3, again.size, "the extension taken back, and the launcher moved: ${again.joinToString("\n")}")
        assertEquals("moonshine.plants.msplant", registry.read(".msplant"))
        assertEquals("\"D:\\Apps\\MoonshinePlants\\MoonshinePlants.exe\" \"%1\"", registry.read("moonshine.plants.msplant\\shell\\open\\command"))
        assertEquals(2, told)
    }

    @Test
    fun windowsRegistryWritesARegistryFileOfAnyText() {
        val file = WindowsRegistry.registryFile(
            listOf(
                RegistryValue("moonshine.plants.msplant\\shell\\open\\command", null, "\"C:\\A b\\Plants.exe\" \"%1\""),
                RegistryValue(".msplant", null, "moonshine.plants.msplant"),
                RegistryValue(".msplant", "Content Type", "application/x-moonshine-plant"),
            ),
        )
        assertEquals(
            "Windows Registry Editor Version 5.00\r\n" +
                "\r\n[HKEY_CURRENT_USER\\Software\\Classes\\moonshine.plants.msplant\\shell\\open\\command]\r\n" +
                "@=\"\\\"C:\\\\A b\\\\Plants.exe\\\" \\\"%1\\\"\"\r\n" +
                "\r\n[HKEY_CURRENT_USER\\Software\\Classes\\.msplant]\r\n" +
                "@=\"moonshine.plants.msplant\"\r\n" +
                "\"Content Type\"=\"application/x-moonshine-plant\"\r\n",
            file,
        )
    }

    /** The system's programs as a test answers for them, each command kept as it was asked. */
    private class Programs(private val defaultOpener: () -> String) : CommandRunner {
        val ran = ArrayList<List<String>>()
        override fun run(command: List<String>): CommandResult {
            ran += command
            return if (command.take(3) == listOf("xdg-mime", "query", "default")) CommandResult(0, defaultOpener() + "\n") else CommandResult(0, "")
        }
    }

    @Test
    fun linuxWritesTheTypeAndADesktopEntryOnceAndTakesTheDefaultUnlessThePersonChoseAnother() {
        val data = scratch.resolve("share")
        var opener = ""
        val programs = Programs { opener }
        val launcher = scratch.resolve("MoonshinePlants/bin/MoonshinePlants").also { it.parent.createDirectories() }
        scratch.resolve("MoonshinePlants/lib").createDirectories()
        val picture = scratch.resolve("MoonshinePlants/lib/MoonshinePlants.png")
        javax.imageio.ImageIO.write(java.awt.image.BufferedImage(256, 256, java.awt.image.BufferedImage.TYPE_INT_ARGB), "png", picture.toFile())
        val linux = LinuxAssociations(data, programs)
        val said = linux.ensure(app, launcher)
        assertEquals(4, said.size, said.joinToString("\n"))
        // The icon among the person's own, by name, as a directory a new version replaces would not keep it.
        assertContentEquals(java.nio.file.Files.readAllBytes(picture), java.nio.file.Files.readAllBytes(data.resolve("icons/hicolor/256x256/apps/moonshine-plants.png")))
        val mime = data.resolve("mime/packages/moonshine-plants.xml").readText()
        assertTrue("<mime-type type=\"application/x-moonshine-plant\">" in mime && "<glob pattern=\"*.msplant\"/>" in mime, mime)
        val desktop = data.resolve("applications/moonshine-plants.desktop").readText()
        // A backslash, as a Windows path holds, is written as the desktop entry spec asks: four of them in a quoted argument.
        assertTrue("Exec=\"${launcher.toString().replace("\\", "\\\\\\\\")}\" %f\n" in desktop, desktop)
        assertTrue("MimeType=application/x-moonshine-plant;\n" in desktop, desktop)
        assertTrue("Icon=moonshine-plants\n" in desktop, desktop)
        assertEquals(
            listOf(
                listOf("update-mime-database", data.resolve("mime").toString()),
                listOf("update-desktop-database", data.resolve("applications").toString()),
                listOf("xdg-mime", "query", "default", "application/x-moonshine-plant"),
                listOf("xdg-mime", "default", "moonshine-plants.desktop", "application/x-moonshine-plant"),
            ),
            programs.ran,
        )

        programs.ran.clear()
        opener = "moonshine-plants.desktop"
        assertTrue(linux.ensure(app, launcher).isEmpty(), "so already, nothing changes")
        assertEquals(listOf(listOf("xdg-mime", "query", "default", "application/x-moonshine-plant")), programs.ran)

        opener = "org.someone.Viewer.desktop"
        assertTrue(linux.ensure(app, launcher).isEmpty(), "the person chose another program: it stays theirs")
    }

    /** A program listed under Open with for code, never a type's default, as the IDE is. */
    private val ide = object : FileOpener {
        override val id = "ide"
        override val name = "moonshine IDE"
        override val fileTypes = listOf(
            FileType("kt", "Kotlin source", "text/x-kotlin", "org.kotlinlang.kotlin", declares = false),
            FileType("slang", "Slang shader", "text/x-slang", "cat.isy.moonshine.slang"),
        )
        override val takesDefault = false
        override val categories = listOf("Development", "IDE")
    }

    @Test
    fun windowsTellsTheLauncherHasItsFilesByWhatTheRegistryMeansNotItsExactText() {
        val registry = Memory()
        val windows = WindowsAssociations(registry) {}
        val launcher = Path.of("C:\\Users\\a\\AppData\\Local\\moonshine\\MoonshinePlants.exe")
        windows.ensure(app, launcher)
        // As Windows or another tool may write them back: the path cased otherwise, its separators either way, unquoted.
        registry.values["moonshine.plants.msplant\\shell\\open\\command" to null] = "\"c:\\users\\A\\appdata\\local\\moonshine\\.\\moonshineplants.EXE\" \"%1\""
        registry.values["moonshine.plants.msplant\\defaulticon" to null] = "C:/Users/a/AppData/Local/moonshine/MoonshinePlants.exe,0"
        registry.values[".msplant" to "Content Type"] = "Application/X-Moonshine-Plant"
        assertTrue(windows.associated(app, launcher), "the same program, written otherwise")
        assertTrue(windows.ensure(app, launcher).isEmpty(), "and nothing is written again")
        assertFalse(windows.associated(app, Path.of("C:\\Users\\a\\AppData\\Local\\moonshine\\apps\\moonshine-plants-1f2e\\MoonshinePlants.exe")), "another copy is another program")
        registry.values["moonshine.plants.msplant\\shell\\open\\command" to null] = "\"C:\\Users\\a\\AppData\\Local\\moonshine\\MoonshinePlants.exe\" \"%1\" --new"
        assertFalse(windows.associated(app, launcher), "the same program asked something else")
    }

    @Test
    fun windowsLeavesTheExtensionsOwnClassAloneWhereThePersonChoseAnOpenerInWindows() {
        val registry = Memory()
        val windows = WindowsAssociations(registry) {}
        val launcher = Path.of("C:\\Program Files\\MoonshinePlants\\MoonshinePlants.exe")
        registry.choices[".msplant"] = "Applications\\notepad.exe"
        val written = windows.ensure(app, launcher)
        assertNull(registry.read(".msplant"), "a class Windows would not use is not written: $written")
        assertEquals("", registry.read(".msplant\\OpenWithProgids", "moonshine.plants.msplant"), "it is still listed under Open with")
        assertTrue(windows.associated(app, launcher), "nothing left to offer, so the offer is not made again")
        registry.choices.remove(".msplant")
        assertFalse(windows.associated(app, launcher), "the choice gone, the extension's class is wanted again")
    }

    @Test
    fun windowsListsAProgramThatTakesNoDefaultUnderOpenWithAloneLeavingEachExtensionsOwnClass() {
        val registry = Memory()
        registry.values[".kt" to null] = "SomeIde.kt"
        val windows = WindowsAssociations(registry) {}
        val launcher = Path.of("C:\\Users\\a\\moonshine-ide.exe")
        assertFalse(windows.associated(ide, launcher))
        windows.ensure(ide, launcher)
        assertEquals("SomeIde.kt", registry.read(".kt"), "the program a double-click starts stays the person's")
        assertNull(registry.read(".slang"), "no extension is given a class of its own")
        assertNull(registry.read(".kt", "Content Type"))
        assertEquals("", registry.read(".kt\\OpenWithProgids", "moonshine.ide.kt"))
        assertEquals("\"C:\\Users\\a\\moonshine-ide.exe\" \"%1\"", registry.read("moonshine.ide.slang\\shell\\open\\command"))
        assertTrue(windows.associated(ide, launcher))
        assertTrue(windows.wanted(ide, launcher).none { it.key.startsWith("HKLM") || it.key.contains("Machine") }, "the person's own classes alone")
    }

    @Test
    fun linuxOffersAProgramThatTakesNoDefaultForItsTypesAndNeverAsksXdgMimeToMakeItOne() {
        val data = scratch.resolve("share-ide")
        val programs = Programs { "org.someone.Editor.desktop" }
        val launcher = scratch.resolve("moonshine-ide/bin/moonshine-ide").also { it.parent.createDirectories() }
        val linux = LinuxAssociations(data, programs)
        linux.ensure(ide, launcher)
        val mime = data.resolve("mime/packages/moonshine-ide.xml").readText()
        assertTrue("text/x-slang" in mime && "text/x-kotlin" !in mime, "only the type no system knows is named to it: $mime")
        val desktop = data.resolve("applications/moonshine-ide.desktop").readText()
        assertTrue("MimeType=text/x-kotlin;text/x-slang;\n" in desktop && "Categories=Development;IDE;\n" in desktop, desktop)
        assertTrue(programs.ran.none { it.firstOrNull() == "xdg-mime" }, "no default asked of, nor set: ${programs.ran}")
        assertTrue(linux.associated(ide, launcher), "offered, it is as wanted, whatever opens the files by default")
    }

    @Test
    fun theEditorTakesMoonshineFilesOnWindowsAndTellsWhetherItHasThem() {
        val registry = Memory()
        val windows = WindowsAssociations(registry) {}
        val launcher = Path.of("C:\\Program Files\\moonshine\\moonshine.exe")
        assertFalse(windows.associated(editorFiles, launcher))
        windows.ensure(editorFiles, launcher)
        assertTrue(windows.associated(editorFiles, launcher))
        assertEquals("moonshine.editor.moonshine", registry.read(".moonshine"))
        assertTrue(registry.values.keys.all { it.first.startsWith(".moonshine") || it.first.startsWith("moonshine.editor.moonshine") }, "nothing but .moonshine is written: ${registry.values.keys}")
        assertEquals("\"C:\\Program Files\\moonshine\\moonshine.exe\" \"%1\"", registry.read("moonshine.editor.moonshine\\shell\\open\\command"))
        assertFalse(windows.associated(editorFiles, Path.of("D:\\moonshine\\moonshine.exe")), "another launcher does not have them")
        registry.values[".project" to null] = "Eclipse.Project"
        assertTrue(windows.associated(editorFiles, launcher), "another program's .project is none of moonshine's business")
        registry.values[".moonshine" to null] = "Other.File"
        assertFalse(windows.associated(editorFiles, launcher), ".moonshine taken by another program")
    }

    @Test
    fun linuxTakesTheEditorsProjectFilesWhenAsked() {
        val data = scratch.resolve("share")
        var opener = "org.someone.Viewer.desktop"
        val programs = Programs { opener }
        val launcher = scratch.resolve("moonshine/bin/moonshine")
        val linux = LinuxAssociations(data, programs)
        val mime = LinuxAssociations.mimeInfo(editorFiles)
        assertEquals(1, Regex("<glob ").findAll(mime).count(), mime)
        assertTrue("<glob pattern=\"*.moonshine\"/>" in mime, mime)
        assertTrue("MimeType=application/x-moonshine-project;\n" in LinuxAssociations.desktopFile(editorFiles, launcher))
        assertFalse(linux.associated(editorFiles, launcher))
        val said = linux.ensure(editorFiles, launcher, take = true)
        assertTrue(said.any { it.startsWith("Made moonshine-editor.desktop the default") }, "asked for, it takes the type from another: ${said.joinToString("\n")}")
        opener = "moonshine-editor.desktop"
        assertTrue(linux.associated(editorFiles, launcher))
    }

    @Test
    fun macOsRegistersTheBundleWithLaunchServicesOnceUntilItMovesOrChanges() {
        val bundle = scratch.resolve("Moonshine Plants.app")
        val launcher = bundle.resolve("Contents/MacOS/MoonshinePlants").also { it.parent.createDirectories() }
        bundle.resolve("Contents/Info.plist").writeText("<plist/>")
        val programs = Programs { "" }
        val mac = MacAssociations(scratch.resolve("home/${MacAssociations.STAMP}"), programs)
        assertEquals(1, mac.ensure(launcher).size)
        assertEquals(listOf(listOf(MacAssociations.LSREGISTER, "-f", bundle.toString())), programs.ran)
        assertTrue(mac.ensure(launcher).isEmpty(), "registered already")
        bundle.resolve("Contents/Info.plist").writeText("<plist>changed</plist>")
        assertEquals(1, mac.ensure(launcher).size, "a changed bundle is registered again")
        assertEquals(2, programs.ran.size)
        assertTrue(mac.ensure(scratch.resolve("bin/MoonshinePlants")).isEmpty(), "a launcher in no bundle registers nothing")
    }
}
