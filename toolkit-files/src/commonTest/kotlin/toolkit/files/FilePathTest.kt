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
        assertEquals("C:/Users/Ella Cat/My Games", FilePath.of("c:\\Users\\Ella Cat\\My Games\\").text)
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
}
