package com.isycat.editormodule.desktopapp

import com.isycat.editormodule.frame.runEditor
import toolkit.files.Product

/** The notes program on the JVM ([runEditor]). */
fun main(args: Array<String>) {
    Product.start(PRODUCT, COMPANY)
    runEditor(notes, args, notesModules())
}
