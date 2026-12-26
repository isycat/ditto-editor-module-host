package com.isycat.editormodule.host

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.Product

/** What quick search finds of a directory in a native program: what the JVM's host finds of it (EDITOR-111). */
class FilesOfTest {
    private fun deleteAll(path: FilePath) {
        if (Disk.kind(path) == FileKind.DIRECTORY) for (entry in Disk.entries(path)) deleteAll(entry.path)
        Disk.delete(path)
    }

    /** The files of [directory] under a new directory holding [files], from that new one. */
    private fun found(files: Map<String, String>, directory: String = ""): List<String> {
        // What the person's file view shows is kept in the product's home.
        runCatching { Product.start("testprod", "testco") }
        val root = Disk.temporaryDirectory("files-of")
        try {
            for ((name, text) in files) Disk.write(root.resolve(name), text.encodeToByteArray())
            val at = if (directory.isEmpty()) root else root.resolve(directory)
            return runBlocking { NativeHost(Dispatchers.Unconfined).filesOf(at) { true } }.map { it.relativeTo(root) }
        } finally {
            deleteAll(root)
        }
    }

    private val project = mapOf(
        ".gitignore" to "build/\n*.log\n!kept.log\n",
        "a.txt" to "", "run.log" to "", "kept.log" to "", "build/out.txt" to "", "build/deep/out.txt" to "",
        "src/.gitignore" to "made.txt\n", "src/made.txt" to "", "src/b.txt" to "", "src/build/out.txt" to "",
        "made.txt" to "",
    )

    @Test
    fun leavesOutWhatGitIgnores() {
        val inGit = project + (".git/HEAD" to "ref: refs/heads/main\n") + (".git/info/exclude" to "a.txt\n")
        assertEquals(listOf("kept.log", "made.txt", "src/b.txt"), found(inGit))
        assertEquals(listOf("src/b.txt"), found(inGit, "src"), "a directory inside the work tree goes by the rules above it too")
    }

    @Test
    fun findsAllButDotfilesOutsideGit() {
        assertEquals(project.keys.filter { ".gitignore" !in it }.sorted(), found(project))
    }
}
