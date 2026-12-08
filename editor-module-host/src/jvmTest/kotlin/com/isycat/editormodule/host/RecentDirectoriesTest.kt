package com.isycat.editormodule.host

import java.io.File
import toolkit.files.FilePath
import toolkit.files.filePath
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/** Recent files' directories, shortened as they are told apart, on any system: under its own root, in its own separators. */
class RecentDirectoriesTest {
    /** The root of the drive or file system the tests run on: `C:\` on Windows, `/` elsewhere. */
    private val root = Path.of("").toAbsolutePath().root.toString()

    private fun path(vararg names: String): FilePath = Path.of(root, *names).filePath

    /** A directory as shown: the root, then [names] apart by the system's separator. */
    private fun shown(vararg names: String) = root + names.joinToString(File.separator)

    @Test
    fun `files of the same name show the directories that tell them apart`() {
        val taper = path("w", "zz-scratch", "birch", "plants-pf-taper", "birch.plant")
        val age = path("w", "zz-scratch", "birch", "plants-age", "birch.plant")
        val project = path("moonshine-projects", "lantern-hollow", "assets", "plants", "birch", "birch.plant")
        val directories = recentDirectories(listOf(taper, age, project))
        assertEquals(
            listOf(shown("w", "zz-scratch", "birch", "plants-pf-taper"), shown("w", "zz-scratch", "birch", "plants-age"), shown("\u2026", "plants", "birch")),
            directories.values.toList(),
        )
    }

    @Test
    fun `a long directory keeps more of its end where its last directories are another file's too`() {
        val one = path("moonshine-projects", "one", "assets", "plants", "birch", "birch.plant")
        val two = path("moonshine-projects", "two", "assets", "plants", "birch", "birch.plant")
        val directories = recentDirectories(listOf(one, two))
        assertEquals(shown("\u2026", "one", "assets", "plants", "birch"), directories[one])
        assertEquals(shown("\u2026", "two", "assets", "plants", "birch"), directories[two])
    }

    @Test
    fun `a short directory shows whole`() {
        val file = path("w", "zz-scratch", "wibble-tree.msplant")
        assertEquals(shown("w", "zz-scratch"), recentDirectories(listOf(file))[file])
    }
}
