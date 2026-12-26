package toolkit.files

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilePathTest {
    @Test
    fun twoPathsToOnePlaceAreEqual() {
        assertEquals(FilePath.of("/home/me/plants/oak.plant"), FilePath.of("/home//me/./notes/../plants/oak.plant/"))
        assertEquals("C:/Users/Sam Doe/My Games", FilePath.of("c:\\Users\\Sam Doe\\My Games\\").text)
        assertEquals("/", FilePath.of("/..").text, "nothing is above a root")
        assertEquals("../shared", FilePath.of("a/../../shared").text, "a relative path keeps what it climbs")
    }

    @Test
    fun namesParentsAndExtensions() {
        val oak = FilePath.of("/home/me/oak.tree.plant")
        assertEquals("oak.tree.plant", oak.name)
        assertEquals("plant", oak.extension)
        assertEquals("oak.tree", oak.nameWithoutExtension)
        assertEquals(FilePath.of("/home/me"), oak.parent)
        assertEquals("", FilePath.of("/home/.gitignore").extension, "a leading dot names, it does not extend")
        assertNull(FilePath.of("/").parent)
        assertEquals(FilePath.of("C:/"), FilePath.of("C:/games").parent)
        assertNull(FilePath.of("oak").parent)
        assertEquals(listOf("home", "me", "oak.tree.plant"), oak.names)
    }

    @Test
    fun patternsOfAFileDialogMatchNamesOfAnyCase() {
        assertTrue(fileNameMatches("Cat.PNG", listOf("*.jpg", "*.png")))
        assertFalse(fileNameMatches("png", listOf("*.png")))
        assertFalse(fileNameMatches("cat.png", emptyList()))
        assertTrue(fileNameMatches("README", listOf("*")))
    }

    @Test
    fun resolvingAndWithin() {
        val home = FilePath.of("/home/me")
        assertEquals(FilePath.of("/home/me/plants/elm"), home.resolve("plants/elm"))
        assertEquals(FilePath.of("/srv"), home.resolve("/srv"), "an absolute path is itself")
        assertEquals(FilePath.of("/home/you"), home.resolve("../you"))
        assertEquals(FilePath.of("/home/me.bak"), home.sibling("me.bak"))
        assertTrue(home.resolve("a/b").startsWith(home))
        assertFalse(FilePath.of("/home/meadow").startsWith(home), "a name that begins the same is not within")
        assertTrue(FilePath.of("/x").startsWith(FilePath.of("/")))
        assertEquals("a/b", home.resolve("a/b").relativeTo(home))
        assertTrue(FilePath.of("D:/w").isAbsolute)
        assertFalse(FilePath.of("w/x").isAbsolute)
    }

    /** A path put together from two that are read already is the one the whole text reads as, with its name and parent (EDITOR-27). */
    @Test
    fun resolvingIsReadingTheTwoAsOne() {
        val froms = listOf("/", "/home/me", "C:/", "C:/w", "a", "a/b", "..", "../a", "//server/share/", "//server/share/w")
        val others = listOf("b", "b/c.txt", ".git", "..", "../c", ".", "./b", "b/", "b//c", "b/./c", "b/../c", "b\\c", "...", "a..", "b:c", "x/C:", "")
        for (windows in listOf(false, true)) for (from in froms) for (other in others) {
            val base = FilePath.of(from, windows)
            val whole = FilePath.of(if (base.text.endsWith('/')) base.text + other else "${base.text}/$other", windows)
            val resolved = base.resolve(other)
            assertEquals(whole.text, resolved.text, "$from and $other, windows $windows")
            assertEquals(whole, resolved)
            assertEquals(resolved.names.lastOrNull().orEmpty(), resolved.name)
            val above = resolved.names.dropLast(1)
            assertEquals(if (resolved.names.isEmpty() || above.isEmpty() && !resolved.isAbsolute) null else resolved.root + above.joinToString("/"), resolved.parent?.text)
        }
        assertEquals("/server/share", FilePath.of("/", windows = true).resolve("server/share").text, "a directory of the root's, not a share")
    }

    @Test
    fun aDriveNamedWithoutItsSlashIsItsRoot() {
        assertEquals("C:/", FilePath.of("c:").text)
        assertEquals(FilePath.of("C:/"), FilePath.of("C:"))
        assertEquals(FilePath.of("C:/games"), FilePath.of("C:").resolve("games"))
    }

    @Test
    fun onWindowsANetworkShareIsARoot() {
        val project = FilePath.of("\\\\server\\share\\projects\\witchy", windows = true)
        assertEquals("//server/share/projects/witchy", project.text)
        assertEquals("//server/share/", project.root)
        assertTrue(project.isAbsolute)
        assertEquals(listOf("projects", "witchy"), project.names)
        assertEquals("//server/share/projects", project.parent?.text)
        assertEquals("//server/share/", project.parent?.parent?.text)
        assertNull(project.parent?.parent?.parent, "nothing is above a share")
        assertEquals("//server/share/", FilePath.of("//server/share/..", windows = true).text)
        assertEquals(FilePath.of("//server/share/", windows = true), FilePath.of("\\\\server\\share", windows = true), "with or without its last slash")
        assertEquals("//server/share/projects/witchy/assets/a.png", project.resolve("assets/a.png").text)
        assertEquals("assets/a.png", project.resolve("assets/a.png").relativeTo(project))
        assertEquals("//server/share/projects/tetris", project.sibling("tetris").text)
        assertEquals("//server/share/other", FilePath.of("//server/share/", windows = true).sibling("other").text)
        assertEquals(project, project.resolve("C:/games").resolve("//server/share/projects/witchy"), "an absolute path is itself")
        assertFalse(FilePath.of("//server/other/projects", windows = true).startsWith(FilePath.of("//server/share", windows = true)))
        assertEquals("//wsl$/Ubuntu/home/me", FilePath.of("\\\\wsl$\\Ubuntu\\home\\me", windows = true).text)
        assertEquals("/server", FilePath.of("//server", windows = true).text, "a server without a share is no root")
    }

    @Test
    fun onWindowsAPathWrittenForItsOwnCallsIsThePathItNames() {
        assertEquals("D:/w/witchy", FilePath.of("\\\\?\\D:\\w\\witchy", windows = true).text)
        assertEquals("D:/", FilePath.of("\\\\?\\d:", windows = true).text)
        assertEquals("//server/share/witchy", FilePath.of("\\\\?\\UNC\\server\\share\\witchy", windows = true).text)
        val volume = FilePath.of("\\\\?\\Volume{4c1b02c1-d990-11dc-99ae-806e6f6e6963}\\w", windows = true)
        assertEquals("//?/Volume{4c1b02c1-d990-11dc-99ae-806e6f6e6963}/", volume.root, "a volume by its number is a root as it is")
        assertEquals("w", volume.name)
    }

    @Test
    fun onWindowsCaseDoesNotTellPathsApart() {
        val typed = FilePath.of("d:\\W\\Witchy", windows = true)
        val listed = FilePath.of("D:/w/witchy", windows = true)
        assertEquals("D:/W/Witchy", typed.text, "the letters stay as they were given")
        assertEquals(listed, typed)
        assertEquals(listed.hashCode(), typed.hashCode())
        assertEquals(0, listed.compareTo(typed))
        assertTrue(setOf(listed).contains(typed))
        val asset = FilePath.of("D:/w/witchy/Assets/Tree.plant", windows = true)
        assertTrue(asset.startsWith(typed))
        assertEquals("Assets/Tree.plant", asset.relativeTo(typed))
        assertFalse(FilePath.of("D:/w/witchy2", windows = true).startsWith(typed))
        assertEquals(FilePath.of("//SERVER/Share/a", windows = true), FilePath.of("//server/share/A", windows = true))
        assertEquals(FilePath.of("D:/w/STRASSE", windows = true), FilePath.of("D:/w/strasse", windows = true))
        assertTrue(FilePath.of("D:/w/straße", windows = true) != FilePath.of("D:/w/strasse", windows = true), "letter for letter, as Windows compares")
    }

    @Test
    fun elsewhereCaseTellsPathsApartAndTwoSlashesStartAtTheRoot() {
        assertTrue(FilePath.of("/home/Me", windows = false) != FilePath.of("/home/me", windows = false))
        assertFalse(FilePath.of("/home/Me/a", windows = false).startsWith(FilePath.of("/home/me", windows = false)))
        assertEquals("/server/share/a", FilePath.of("//server/share/a", windows = false).text)
        assertEquals("/", FilePath.of("//server/share/a", windows = false).root)
    }
}
