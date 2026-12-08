package com.isycat.editormodule

import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.isDirectory

/**
 * The person's documents directory, wherever the system keeps it: on Windows the Documents known directory, which may be
 * moved to another drive, rather than the directory named so in their home.
 */
fun documentsDirectory(): Path {
    val known = runCatching { javax.swing.filechooser.FileSystemView.getFileSystemView().defaultDirectory?.toPath() }.getOrNull()
    if (known != null && known.isDirectory()) return known
    val home = Path(System.getProperty("user.home"))
    val documents = home.resolve("Documents")
    return if (documents.isDirectory()) documents else home
}
