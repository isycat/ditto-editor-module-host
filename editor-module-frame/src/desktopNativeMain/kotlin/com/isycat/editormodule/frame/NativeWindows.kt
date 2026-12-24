// Compose gives a window what another composition provides (CompositionLocalContext) only through its scene, which it
// shows to itself alone. Were it gone, this would not compile.
@file:Suppress("INVISIBLE_REFERENCE")
@file:OptIn(InternalComposeUiApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.scene.LocalComposeScene
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.skia.Bitmap
import toolkit.bugs.BugFiling
import toolkit.ui.EditorTheme
import toolkit.ui.LocalLayerKeys
import toolkit.ui.Theme
import toolkit.ui.WindowFileDialogs
import toolkit.ui.WindowOfItsOwn
import toolkit.ui.scaled

/**
 * A native program's dialogs ([FrameWindows]), as the JVM's: each a window of its own over the one it opens from, which
 * stays over it, takes its input until it closes and closes with it, wearing [icon]. The person moves it anywhere on
 * the desktop. A tab stays on its bar: a native program has one window of documents.
 */
internal class NativeWindows(private val icon: Painter?) : FrameWindows {
    override val tearsOff: Boolean get() = false
    override val popupsAreLayers: Boolean get() = true

    @Composable
    override fun Dialog(
        title: String,
        size: DpSize,
        titleColor: Color,
        resizable: Boolean,
        onClose: () -> Unit,
        onPreviewKey: (KeyEvent) -> Boolean,
        content: @Composable (Modifier) -> Unit,
    ) {
        val colors = Theme.colors
        val outer = scaled(size)
        val dialog = remember { OpenDialog(DialogLook(title, outer, icon, resizable, titleColor, colors.text, colors.border)) }
        val over = LocalOpenDialog.current
        CompositionLocalProvider(LocalOpenDialog provides dialog) {
            // What this composition provides, the program's own locals among it, holds in the dialog too.
            val locals = currentCompositionLocalContext
            SideEffect { dialog.locals = locals }
        }
        SideEffect {
            dialog.onClose = onClose
            dialog.onPreviewKey = onPreviewKey
            dialog.content = content
            dialog.titled(title)
        }
        DisposableEffect(dialog) {
            NativeDialogs.open(dialog, over)
            onDispose { NativeDialogs.close(dialog) }
        }
    }
}

/** How a dialog's window looks as it opens: [size] is the whole window's, its frame included, as AWT sizes a window. */
internal class DialogLook(
    val title: String,
    val size: DpSize,
    val icon: Painter?,
    val resizable: Boolean,
    val caption: Color,
    val text: Color,
    val border: Color,
)

/** A dialog's window, as its system has it ([NativeDesktop.dialog]). On the main thread, outside a frame. */
internal interface DialogWindow {
    /** What an embedded view's window goes in ([LocalEditorParent]). */
    val parent: Long

    fun entitle(title: String)

    /** Whether the window takes input, where the system keeps it from one that does not. */
    fun takesInput(takes: Boolean)

    /** Brings it to the front, with the keyboard. */
    fun raise()

    fun capture(): Bitmap

    /** Where it stands, its frame included; null where the system does not say. */
    fun place(): WindowPlace?

    fun close()
}

/** A dialog of [NativeWindows], from its composing until it leaves the composition. */
internal class OpenDialog(val look: DialogLook) {
    var locals: CompositionLocalContext? by mutableStateOf(null)
    var onClose: () -> Unit by mutableStateOf({})
    var onPreviewKey: (KeyEvent) -> Boolean by mutableStateOf({ false })
    var content: @Composable (Modifier) -> Unit by mutableStateOf({})

    /** Its window, while it has one. */
    var window: DialogWindow? = null

    /** The dialog it opened from; null for the program's main window. */
    var over: OpenDialog? = null

    /** It left the composition: no window opens for it any more. */
    var left = false

    private var title = look.title

    fun titled(title: String) {
        if (title == this.title) return
        this.title = title
        CoroutineScope(NativeDesktop.mainThread).launch { window?.entitle(title) }
    }

    /** What its window holds: composed by the window's own scene, within what the window it opened from provides. */
    @Composable
    fun Show() {
        val scene = LocalComposeScene.current ?: return
        val locals = locals
        SideEffect { scene.compositionLocalContext = locals }
        // Nothing of the dialog's before those are there: its content needs what its program provides.
        if (LocalOpenDialog.current !== this) return
        WindowOfItsOwn {
            OfWindow({ window?.parent ?: 0L }) {
                CompositionLocalProvider(LocalEmbeddedObscured provides { false }, LocalHostFocus provides { window?.raise() }) {
                    WindowFileDialogs { EditorTheme { Content() } }
                }
            }
        }
        NativeDialogs.Blocking(this)
    }

    @Composable
    private fun Content() {
        // F12 reports what this window shows, as each of the JVM's windows does its own; the last crash is the main window's to tell.
        val reports = rememberWindowReports(crashes = false, source = { BugFiling.source }) { checkNotNull(window) { "the dialog is not open" }.capture() }
        val writing = reports.reporter.draft != null
        val keyboard = remember { FocusRequester() }
        var within by remember { mutableStateOf(false) }
        var own by remember { mutableStateOf(false) }
        // Compose gives keys only to what has the keyboard: while nothing in the dialog has it, the dialog itself does.
        LaunchedEffect(within) { if (!within) keyboard.requestFocus() }
        Box(
            Modifier.fillMaxSize().background(look.caption)
                .onPreviewKeyEvent { reports.key(it) || !writing && onPreviewKey(it) }
                .onKeyEvent { event -> (!writing && event.type == KeyEventType.KeyDown && event.key == Key.Escape).also { if (it) onClose() } }
                .focusRequester(keyboard)
                .onFocusChanged {
                    within = it.hasFocus
                    own = it.isFocused
                }
                // Never a stop of Tab's.
                .focusProperties { canFocus = own || !within }
                .focusTarget(),
        ) {
            // Its menus have the keyboard to themselves, and leave F12 to it.
            CompositionLocalProvider(LocalLayerKeys provides reports::key) { content(Modifier.fillMaxSize()) }
            reports.Show()
        }
    }
}

/** The dialog a composition is in; null in the program's main window. */
internal val LocalOpenDialog = staticCompositionLocalOf<OpenDialog?> { null }

/** The program's dialogs that have a window, each opened after those before it. The last one alone takes input. */
internal object NativeDialogs {
    private val open = mutableStateListOf<OpenDialog>()

    /** Their windows, the newest last: for tests. */
    internal val windows: List<DialogWindow> get() = open.mapNotNull { it.window }

    private val main get() = CoroutineScope(NativeDesktop.mainThread)

    /** The program's main window closes, or has closed: no dialog opens over it. */
    private var ended = false

    /** The main window opens. */
    fun begin() {
        ended = false
    }

    /** Opens [dialog]'s window over [over]'s, or the main one: between two frames, as a window draws its first as it opens. */
    fun open(dialog: OpenDialog, over: OpenDialog?) {
        main.launch {
            if (dialog.left || ended) return@launch
            dialog.over = over
            dialog.window = NativeDesktop.dialog(dialog.look, over?.window, onCloseRequest = { if (open.lastOrNull() === dialog) dialog.onClose() }) { dialog.Show() }
            open += dialog
            inputs()
        }
    }

    /** Closes [dialog]'s window, which left the composition: between two frames, as its composition ends with it. */
    fun close(dialog: OpenDialog) {
        dialog.left = true
        main.launch { closed(dialog) }
    }

    private fun closed(dialog: OpenDialog) {
        val window = dialog.window ?: return
        // Those opened from it go first.
        for (its in open.filter { it.over === dialog }) closed(its)
        val wasLast = open.lastOrNull() === dialog
        open -= dialog
        // The one under it takes input again before this one goes: the system gives the keyboard to a window that takes it.
        inputs()
        dialog.window = null
        window.close()
        if (wasLast) open.lastOrNull()?.window?.raise() ?: if (!ended) NativeDesktop.focusWindow() else Unit
    }

    /** Closes every dialog, the newest first, as the main window is about to. On the main thread, outside a frame. */
    fun end() {
        ended = true
        while (true) closed(open.lastOrNull() ?: return)
    }

    private fun inputs() {
        val last = open.lastOrNull()
        NativeDesktop.takesInput(last == null)
        for (dialog in open) dialog.window?.takesInput(dialog === last)
    }

    /**
     * Over the content of [dialog]'s window, or the main one's where null, while a newer dialog is open: takes every press
     * and key, and a press brings the dialog to the front, as a modal window of the system's does.
     */
    @Composable
    fun Blocking(dialog: OpenDialog?) {
        val last = open.lastOrNull() ?: return
        if (last === dialog) return
        val newest by rememberUpdatedState(last)
        Popup(onDismissRequest = { newest.window?.raise() }, properties = PopupProperties(focusable = true)) {}
    }
}

/** [content] of a native program's main window, whose dialogs are [windows] ([LocalFrameWindows]). */
@Composable
internal fun WithDialogWindows(windows: NativeWindows, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalFrameWindows provides windows, content = content)
    NativeDialogs.Blocking(null)
}
