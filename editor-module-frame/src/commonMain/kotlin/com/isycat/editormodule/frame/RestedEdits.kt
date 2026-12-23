package com.isycat.editormodule.frame

import androidx.compose.runtime.snapshotFlow
import com.isycat.editormodule.host.HostDocuments
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.ui.AutoSave

/** How often edits are looked at while they are waited on to rest. */
private const val LOOK_MILLIS = 500L

/**
 * Saves the documents that save by themselves once edits have rested for [AutoSave.idleSeconds], for as long as it runs.
 * It looks at them every [LOOK_MILLIS] only while one has work to save: with none such open, or saving by itself turned
 * off, it sleeps until that changes, and with all of them saved until one says it is not. A document need not keep what
 * it says of its edits in Compose's state, so they are looked at once every [AutoSave.idleSeconds] as well.
 */
internal suspend fun HostDocuments.saveRestedEdits() {
    // What the edits came to as they were last saved: a save that failed, or waits, is tried again only after as long.
    var tried: Int? = null
    while (true) {
        snapshotFlow { savesAny() }.first { it }
        val idle = idleMillis()
        if (!savesAny(unsaved = true)) {
            tried = null
            withTimeoutOrNull(idle) { snapshotFlow { savesAny(unsaved = true) || !savesAny() }.first { it } }
            continue
        }
        var seen = editsMade()
        if (seen == tried) {
            withTimeoutOrNull(idle) { snapshotFlow { editsMade() }.first { it != seen } }
            if (editsMade() != seen) continue
        } else {
            var quiet = 0L
            while (quiet < idleMillis() && savesAny(unsaved = true)) {
                delay(LOOK_MILLIS)
                val now = editsMade()
                quiet = if (now == seen) quiet + LOOK_MILLIS else 0
                seen = now
            }
        }
        tried = seen
        autoSave()
    }
}

private fun idleMillis(): Long = maxOf(AutoSave.idleSeconds * 1000L, LOOK_MILLIS)

/** Whether a document is open that saves by itself; [unsaved], one that has work to save. */
private fun HostDocuments.savesAny(unsaved: Boolean = false): Boolean =
    AutoSave.enabled && documents.any { it.savesByItself && !it.untitled && (!unsaved || it.dirty) }
