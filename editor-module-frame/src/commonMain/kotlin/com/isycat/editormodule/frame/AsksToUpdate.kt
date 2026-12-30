package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.SessionHome
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import toolkit.appshell.UpdatePrompt
import toolkit.appshell.update.Updates
import toolkit.updates.Updater

/** Looks for a newer version of [program] once its window shows, and asks about it over that ([EditorProgram.updates]), nothing else being asked. */
@Composable
internal fun AsksToUpdate(state: HostDocuments, program: EditorProgram) {
    val updates = state.updates ?: return
    val scope = rememberCoroutineScope()
    LaunchedEffect(updates) {
        withFrameNanos {}
        launch {
            delay(RUNS_WELL_AFTER)
            updates.started()
        }
        updates.look()
    }
    val asksElse = state.asking != null || state.aboutOpen || !state.takesInput || program.actionBar != null && state.settings.interfaceSettings.asksActionBar
    if (asksElse) return
    UpdatePrompt(
        updates, program.name,
        onNow = { scope.launch { updates.now(state::quitToStartAnew) } },
        onNextLaunch = { scope.launch { updates.nextLaunch() } },
    )
}

/**
 * What updates a [program] that names where from. Made first thing in its run ([start]): one that is only a look at whether
 * this version starts ends there, before any window and before anything of the person's is read.
 */
internal class ProgramUpdates(private val program: EditorProgram) {
    /** What was said before there was a log. */
    private val early = ArrayList<String>()
    private var log: ((String) -> Unit)? = null
    private val updater = program.updates?.let { Updater(it, program.id, program.version) { line -> log?.invoke(line) ?: early.add(line) } }

    /** Started with [arguments]. A version just put in place is known to run once its window has shown for a while. */
    fun start(arguments: List<String>) {
        updater?.start(arguments, settles = null)
    }

    /** The question whether to update, its choices kept in [home] and what is done said to [log]; null where there is nothing to update. */
    fun asked(home: SessionHome, log: (String) -> Unit): Updates? {
        this.log = log
        early.forEach(log)
        val preferences = home.preferences ?: return null
        return if (updater?.canUpdate == true) Updates(updater, program.version.orEmpty(), preferences) else null.also { if (updater != null) log("no updates: the program runs from no single file, or has no version") }
    }
}

/** How long a version just put in place runs before it is known to run, ms. */
private const val RUNS_WELL_AFTER = 10_000L
