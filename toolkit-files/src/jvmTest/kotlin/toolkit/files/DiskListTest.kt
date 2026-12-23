package toolkit.files

import java.nio.file.Files
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DiskListTest {
    @Test
    fun aListingGivesEachEntryItsKindSizeAndTimeAndFollowsNoLink() {
        val dir = Files.createTempDirectory("toolkit-list").toRealPath()
        try {
            dir.resolve("a.txt").writeText("one")
            dir.resolve("inner/deeper").createDirectories()
            dir.resolve("inner/deeper/c.txt").writeText("two levels down: not listed")
            Files.createSymbolicLink(dir.resolve("link"), dir.resolve("a.txt"))
            Files.createSymbolicLink(dir.resolve("linked"), dir.resolve("inner"))

            val listed = Disk.list(dir.filePath).associateBy { it.path.name }
            assertEquals(setOf("a.txt", "inner", "link", "linked"), listed.keys)
            // Each as asking for it alone gives it.
            for ((name, stat) in listed) assertEquals(Disk.stat(dir.resolve(name).filePath), stat, name)
            assertEquals(FileKind.FILE, listed.getValue("a.txt").kind)
            assertEquals(3L, listed.getValue("a.txt").size)
            assertEquals(FileKind.DIRECTORY, listed.getValue("inner").kind)
            assertNull(listed.getValue("link").kind, "a link is neither")
            assertNull(listed.getValue("linked").kind)

            // A directory reached by a link is listed, under the link's name.
            assertEquals(listOf(dir.resolve("linked/deeper").filePath), Disk.list(dir.resolve("linked").filePath).map { it.path })
            assertEquals(FileKind.DIRECTORY, Disk.list(dir.resolve("linked").filePath).single().kind)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun whatIsNoDirectoryCannotBeListed() {
        val dir = Files.createTempDirectory("toolkit-list").toRealPath()
        try {
            dir.resolve("a.txt").writeText("one")
            Files.createSymbolicLink(dir.resolve("link"), dir.resolve("a.txt"))
            assertFailsWith<FileProblem> { Disk.list(dir.resolve("a.txt").filePath) }
            assertFailsWith<FileProblem> { Disk.list(dir.resolve("link").filePath) }
            assertFailsWith<FileProblem> { Disk.list(dir.resolve("gone").filePath) }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    /** A directory that may be listed but not gone into (r--): its entries' names can be read, and nothing more. */
    @Test
    fun aDirectoryWhoseEntriesCannotBeReadFailsAndDoesNotComeBackEmpty() {
        val dir = Files.createTempDirectory("toolkit-list").toRealPath()
        try {
            dir.resolve("a.txt").writeText("one")
            val view = Files.getFileAttributeView(dir, java.nio.file.attribute.PosixFileAttributeView::class.java) ?: return
            view.setPermissions(java.nio.file.attribute.PosixFilePermissions.fromString("r--------"))
            // Root reads everything.
            if (Files.exists(dir.resolve("a.txt"))) return println("skipped: this user reads every file")
            assertFailsWith<FileProblem> { Disk.list(dir.filePath) }
        } finally {
            Files.getFileAttributeView(dir, java.nio.file.attribute.PosixFileAttributeView::class.java)
                ?.setPermissions(java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"))
            dir.toFile().deleteRecursively()
        }
    }
}
