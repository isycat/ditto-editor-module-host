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

/** The updates of [program] as it keeps its choices in [home]; null where it has none, or cannot be updated. */
internal fun updatesOf(program: EditorProgram, home: SessionHome, log: (String) -> Unit): Updates? =
    program.updates?.let { Updates.of(it, program.id, program.version, home.preferences, log) }

/** How long a version just put in place runs before it is known to run, ms. */
private const val RUNS_WELL_AFTER = 10_000L
