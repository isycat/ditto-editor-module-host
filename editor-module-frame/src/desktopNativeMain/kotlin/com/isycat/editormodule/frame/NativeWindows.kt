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
import com.isycat.compose.ditto.DittoSized
import com.isycat.compose.ditto.DittoSizes
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.skia.Bitmap
import toolkit.bugs.BugFiling
import toolkit.ui.EditorTheme
import toolkit.ui.LocalLayerKeys
import toolkit.ui.Theme
import toolkit.ui.FileWindow
import toolkit.ui.WindowFileDialogs
import toolkit.ui.WindowOfItsOwn
import toolkit.ui.scaled

/**
 * A native program's windows ([FrameWindows]), as the JVM's. Its dialogs: each a window of its own over the one it opens
 * from, which stays over it, takes its input until it closes and closes with it, wearing [icon]. The person moves it
 * anywhere on the desktop. And the windows beside the main one, for its panels and its documents' tabs ([OpensBeside]).
 */
internal class NativeWindows(private val icon: Painter?) : BesideWindows {
    override val tearsOff: Boolean get() = true
    override val popupsAreLayers: Boolean get() = true

    @Composable
    override fun Beside(state: HostDocuments, program: EditorProgram, search: () -> Unit, searching: Boolean, onSearched: () -> Unit) =
        OpensBeside(this, icon, state, program, search, searching, onSearched)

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
        val over = LocalOpenWindow.current
        dialog.TakesLocals()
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

/** A window over the program's main one or beside it, as its system has it ([NativeDesktop.dialog], [NativeDesktop.beside]). On the main thread, outside a frame. */
internal interface OtherWindow {
    /** What an embedded view's window goes in ([LocalEditorParent]). */
    val parent: Long

    fun entitle(title: String)

    /** Whether the window takes input, where the system keeps it from one that does not. The system's own dialogs belong to the last one told it does. */
    fun takesInput(takes: Boolean)

    /** Brings it to the front, with the keyboard. */
    fun raise()

    fun capture(): Bitmap

    /** Where it stands, its frame included; null where the system does not say. */
    fun place(): WindowPlace?

    fun close()
}

/** A window of [NativeWindows], from its composing until it leaves the composition. */
internal abstract class OpenWindow(title: String) {
    var title = title
        private set

    var locals: CompositionLocalContext? by mutableStateOf(null)
    var onClose: () -> Unit by mutableStateOf({})

    /** Its window, while it has one. */
    var window: OtherWindow? = null

    /** It left the composition: no window opens for it any more. */
    var left = false

    /** Brings its window to the front, with the keyboard. */
    fun raise() {
        window?.raise()
        StagedHand.raised(this)
    }

    fun titled(title: String) {
        if (title == this.title) return
        this.title = title
        CoroutineScope(NativeDesktop.mainThread).launch { window?.entitle(title) }
    }

    /** What the composition it is opened from provides, the program's own locals among it, holds in it too. */
    @Composable
    fun TakesLocals() = CompositionLocalProvider(LocalOpenWindow provides this) {
        val locals = currentCompositionLocalContext
        SideEffect { this.locals = locals }
    }

    /** [content] as the window's own scene composes it, within what the window it opened from provides. */
    @Composable
    protected fun Holds(content: @Composable () -> Unit) {
        val scene = LocalComposeScene.current ?: return
        val locals = locals
        SideEffect { scene.compositionLocalContext = locals }
        // Nothing of its own before those are there: its content needs what its program provides.
        if (LocalOpenWindow.current !== this) return
        WindowOfItsOwn {
            OfWindow({ window?.parent ?: 0L }) {
                CompositionLocalProvider(LocalEmbeddedObscured provides { false }, LocalHostFocus provides { raise() }, toolkit.ui.LocalPopupPlaces provides remember { toolkit.ui.PopupPlaces() }) {
                    WindowFileDialogs(null, remember { FileWindow(modal = this@OpenWindow is OpenDialog, raise = ::raise) }, content)
                }
            }
        }
        NativeDialogs.Blocking(this)
    }
}

/** A dialog of [NativeWindows]. */
internal class OpenDialog(val look: DialogLook) : OpenWindow(look.title) {
    var onPreviewKey: (KeyEvent) -> Boolean by mutableStateOf({ false })
    var content: @Composable (Modifier) -> Unit by mutableStateOf({})

    /** The window it opened from; null for the program's main one. */
    var over: OpenWindow? = null

    /** What its window holds. */
    @Composable
    fun Show() = Holds { EditorTheme { Content() } }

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
            CompositionLocalProvider(LocalLayerKeys provides reports::key, toolkit.ui.LocalBugReporter provides reports.reporter) {
                // Its controls are as large as in a dialog that is a layer.
                DittoSized(DittoSizes.Standard) { content(Modifier.fillMaxSize()) }
            }
            reports.Show()
        }
    }
}

/** The window over the main one or beside it that a composition is in; null in the program's main window. */
internal val LocalOpenWindow = staticCompositionLocalOf<OpenWindow?> { null }

/**
 * The program's windows but the main one: its dialogs that have a window, each opened after those before it, and those
 * beside the main one. The last dialog alone takes input; while there is none, every window does.
 */
internal object NativeDialogs {
    private val open = mutableStateListOf<OpenDialog>()

    private val beside = ArrayList<OpenBeside>()

    /** The one beside the main window that the person turned to last; null for the main one. */
    private var inUse: OpenBeside? = null

    /** The windows beside the main one, the newest last: for tests. */
    internal val besides: List<OtherWindow> get() = beside.mapNotNull { it.window }

    /** Their windows, the newest last: for tests. */
    internal val windows: List<OtherWindow> get() = open.mapNotNull { it.window }

    /** All of them with a window, those beside the main one first, the newest last. */
    fun all(): List<WindowBeside> = (beside + open).filter { it.window != null }.map(::WindowBeside)

    private val main get() = CoroutineScope(NativeDesktop.mainThread)

    /** The program's main window closes, or has closed: no dialog opens over it. */
    private var ended = false

    /** The main window opens. */
    fun begin() {
        StagedHand.begin()
        ended = false
    }

    /** Opens [dialog]'s window over [over]'s, or the main one: between two frames, as a window draws its first as it opens. */
    fun open(dialog: OpenDialog, over: OpenWindow?) {
        main.launch {
            if (dialog.left || ended || over?.left == true) return@launch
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
        if (wasLast) (open.lastOrNull() ?: dialog.over)?.takeIf { it.window != null }?.raise() ?: if (!ended) NativeDesktop.focusWindow() else Unit
    }

    /** Opens [window]'s window beside the main one, as [open] opens a dialog's. */
    fun open(window: OpenBeside) {
        main.launch {
            if (window.left || ended) return@launch
            window.window = NativeDesktop.beside(window.look, onCloseRequest = { if (open.isEmpty()) window.onClose() }) { window.Show(it) }
            beside += window
            inputs()
        }
    }

    /** Closes [window]'s window, which left the composition, with the dialogs over it. */
    fun close(window: OpenBeside) {
        window.left = true
        main.launch { closed(window) }
    }

    private fun closed(window: OpenBeside) {
        val its = window.window ?: return
        for (dialog in open.filter { it.over === window }) closed(dialog)
        beside -= window
        if (inUse === window) inUse = null
        inputs()
        window.window = null
        its.close()
    }

    /** The person turned to [window], the main one where null: the system's own dialogs belong to it from now on. */
    fun turnedTo(window: OpenBeside?) {
        inUse = window
        inputs()
    }

    /** Closes every dialog, the newest first, then the windows beside the main one, as that is about to. On the main thread, outside a frame. */
    fun end() {
        ended = true
        while (true) closed(open.lastOrNull() ?: break)
        while (true) closed(beside.lastOrNull() ?: break)
    }

    private fun inputs() {
        val last = open.lastOrNull()
        if (inUse != null) NativeDesktop.takesInput(last == null)
        for (window in beside) if (window !== inUse) window.window?.takesInput(last == null)
        // Told last, where there is no dialog: the system's own dialogs are then its.
        inUse?.window?.takesInput(last == null) ?: NativeDesktop.takesInput(last == null)
        for (dialog in open) dialog.window?.takesInput(dialog === last)
    }

    /**
     * Over the content of [window], or of the main one where null, while a newer dialog is open: takes every press
     * and key, and a press brings the dialog to the front, as a modal window of the system's does.
     */
    @Composable
    fun Blocking(window: OpenWindow?) {
        val last = open.lastOrNull() ?: return
        if (last === window) return
        val newest by rememberUpdatedState(last)
        Popup(onDismissRequest = { newest.raise() }, properties = PopupProperties(focusable = true)) {}
    }
}

/** [content] of a native program's main window, whose dialogs are [windows] ([LocalFrameWindows]). */
@Composable
internal fun WithDialogWindows(windows: NativeWindows, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalFrameWindows provides windows, content = content)
    NativeDialogs.Blocking(null)
}
