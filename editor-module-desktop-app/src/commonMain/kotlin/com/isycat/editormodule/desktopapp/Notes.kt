package com.isycat.editormodule.desktopapp

import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.sample.NoteModule
import toolkit.ui.Label

/** The program: notes, made of the notes module alone. */
internal val notes = EditorProgram("notes", "Notes", splits = true) { Label("Start a note") }

/** Its modules. */
internal fun notesModules() = listOf(NoteModule())

/** The product it belongs to, which names its directory in the person's home (`~/.notes`). */
internal const val PRODUCT = "notes"
internal const val COMPANY = "isycat"
