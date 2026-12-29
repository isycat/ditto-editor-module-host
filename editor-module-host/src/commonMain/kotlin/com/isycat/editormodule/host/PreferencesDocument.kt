package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.isycat.editormodule.extension.EditorDocument
import toolkit.appshell.keys.KeyRecording
import toolkit.appshell.keys.KeyScope
import toolkit.files.FilePath
import toolkit.text.loc
import toolkit.ui.BackForward
import toolkit.ui.Icons
import toolkit.ui.model.DocumentHistory

/**
 * Preferences, in a tab of its own among the documents ([HostDocuments.openPreferences]): no file's, with nothing to
 * save, as everything in it applies at once. In front of the main window it covers all of it below the title bar, the
 * panels and the status line too, which stay as they are behind it ([HostDocuments.worksOn]).
 */
@Stable
class PreferencesDocument internal constructor(
    private val onEscape: () -> Unit,
    override val backForward: BackForward,
    private val onClosed: () -> Unit,
) : EditorDocument {
    override val file: FilePath? get() = null
    override val title: String get() = "Preferences".loc
    override val tip: String get() = title
    override val icon: ImageVector get() = Icons.Settings
    override val dirty: Boolean get() = false
    override val undo: DocumentHistory? get() = null
    override val editor: String get() = "preferences"
    override val coversWindow: Boolean get() = true

    /** No document's keys act in it. */
    override val keyScope: KeyScope get() = KeyScope.EVERYWHERE

    /** Escape puts it away, where no field, open list or keys being recorded in it took that. */
    override fun keyLeft(event: KeyEvent): Boolean {
        val escape = event.key == Key.Escape && !(event.isCtrlPressed || event.isShiftPressed || event.isAltPressed || event.isMetaPressed)
        if (!escape || event.type != KeyEventType.KeyDown || KeyRecording.active) return false
        onEscape()
        return true
    }

    @Composable
    override fun Content(modifier: Modifier) = LocalPreferencesContent.current(modifier)

    override fun close() = onClosed()
}

/** What a [PreferencesDocument] shows: the program's pages, which the frame gives each of its windows. */
val LocalPreferencesContent: ProvidableCompositionLocal<@Composable (Modifier) -> Unit> = staticCompositionLocalOf { {} }
