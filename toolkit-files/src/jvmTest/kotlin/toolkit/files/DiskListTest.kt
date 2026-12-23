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

    @Test
    fun anEntryThatCannotBeReadFailsTheListingAndIsNotLeftOut() {
        val dir = Files.createTempDirectory("toolkit-list").toRealPath()
        try {
            dir.resolve("a.txt").writeText("one")
            // On Linux and macOS such a directory gives its names and nothing about them.
            if (!dir.toFile().setExecutable(false)) return
            // Whoever runs the tests may read it all the same: Windows' users, and root.
            if (runCatching { Files.size(dir.resolve("a.txt")) }.isSuccess) return
            assertFailsWith<FileProblem> { Disk.list(dir.filePath) }
        } finally {
            dir.toFile().setExecutable(true)
            dir.toFile().deleteRecursively()
        }
    }
}
