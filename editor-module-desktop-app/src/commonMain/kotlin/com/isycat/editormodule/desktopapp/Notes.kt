package com.isycat.editormodule.desktopapp

import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.sample.NoteModule
import toolkit.appshell.update.ReleaseServer
import toolkit.appshell.update.UpdaterConfig
import toolkit.ui.Label

/** The program: notes, made of the notes module alone, updated from where [updates] says, where it says so ([updaterConfig]). */
internal fun notes(updates: String?) = EditorProgram("notes", "Notes", splits = true, updates = updates?.let(::updaterConfig)) { Label("Start a note") }

/**
 * Where a packaged notes program gets its updates, as .github/scripts/updates.py, which updates one as a person's is, writes
 * it beside it: a line each for its version, its releases' key and the address of what stands in for GitHub.
 */
private fun updaterConfig(text: String): UpdaterConfig {
    val (version, key, server) = text.trim().lines().map(String::trim)
    return UpdaterConfig("isycat/notes", key, version = version, server = ReleaseServer(server, server))
}

/** Its modules. */
internal fun notesModules() = listOf(NoteModule())

/** The product it belongs to, which names its directory in the person's home (`~/.notes`). */
internal const val PRODUCT = "notes"
internal const val COMPANY = "isycat"
