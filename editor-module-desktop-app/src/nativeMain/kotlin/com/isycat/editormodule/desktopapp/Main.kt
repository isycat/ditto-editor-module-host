package com.isycat.editormodule.desktopapp

import com.isycat.editormodule.frame.runEditor
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.Product
import toolkit.files.programDirectory

/** The notes program as a native desktop program ([runEditor]). */
fun main(args: Array<String>) {
    Product.start(PRODUCT, COMPANY)
    val updates = programDirectory()?.resolve("updates")?.takeIf { Disk.kind(it) == FileKind.FILE }?.let { Disk.read(it).decodeToString() }
    runEditor(notes(updates), args, notesModules())
}
