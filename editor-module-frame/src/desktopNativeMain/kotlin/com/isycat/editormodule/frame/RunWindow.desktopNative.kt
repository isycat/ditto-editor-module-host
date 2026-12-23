package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.DpSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import toolkit.files.programDirectory
import toolkit.ui.WindowControls
import toolkit.ui.useSymbolFont

/** A program's own window, as [runWindow] gives it to what it draws. */
class OwnWindow internal constructor(
    /** Closes the window, on the main thread whatever thread calls it; [runWindow] then returns. */
    val quit: () -> Unit,
    /** Its controls where its caption came off (Windows, [runWindow]'s ownCaption), for a title bar of its own; null where the system keeps its own. */
    val controls: WindowControls?,
    private val contents: WindowContents,
    /** What the window is to become, while this one's content is still on its way ([become]): what it asks of the frame and the title waits for the window to be its own. */
    private var coming: WindowChange? = null,
) {
    private var frameAsked: (() -> Unit)? = null
    private var titleAsked: String? = null

    /** The window is this one's content's now, titled [title] unless that asked for another. */
    private fun arrived(title: String) {
        coming = null
        NativeDesktop.entitle(titleAsked ?: title)
        frameAsked?.invoke()
    }

    /** Colours the system's frame of the window: [caption] under its edges, with [text] and [border], where it takes colours. */
    fun colourFrame(caption: Color, text: Color, border: Color) {
        val colour = { NativeDesktop.colourFrame(caption, text, border) }
        if (coming != null) frameAsked = colour else colour()
    }

    /** How long ago the process started, in milliseconds, by the system's own record of it. */
    fun millisSinceStart(): Long = NativeDesktop.millisSinceStart()

    /** Titles the window [title], as the system shows it: in its own title bar, on the taskbar, among the windows. */
    fun entitle(title: String) {
        if (coming != null) titleAsked = title else NativeDesktop.entitle(title)
    }

    /**
     * Where the window stands now, to be given back to [become] another time; null where the system does not say. Asked on
     * the main thread, before the window closes. A content not yet seen ([become]) is told where it comes to, never where
     * the one before it stands.
     */
    fun place(): WindowPlace? = coming?.let { NativeDesktop.placeAfter(it) } ?: NativeDesktop.place()

    /**
     * Turns this window into another one of the program's, as a project browser into its editor, in less time than a new
     * window takes to open, and with nothing blank between: [content] is composed, laid out and drawn at the size it comes to while
     * the window still shows what it did. Then its [title], caption, place and content change as one, and the old content
     * leaves the composition. The frames wait while [content] composes, as for any content: what takes long to load is
     * loaded before, off the main thread.
     *
     * It goes to [place], where a screen still shows that, maximised where it was; without one its content takes [size],
     * in the middle of the screen it is on where [centred], else around the middle of where it stands. [ownCaption] and
     * [onCloseRequest] are as [runWindow]'s, and the old ones end with the old content. [content] is given an [OwnWindow]
     * of its own, whose [controls] go with its caption. Any thread may call it; of two calls at once, the last one's
     * content stays.
     *
     * Where a system's window manager gives windows their size (X11), the old content stays until it did.
     */
    fun become(
        title: String,
        size: DpSize,
        place: WindowPlace? = null,
        ownCaption: Boolean = false,
        centred: Boolean = false,
        onCloseRequest: ((quit: () -> Unit) -> Unit)? = null,
        content: @Composable (OwnWindow) -> Unit,
    ) {
        val main = CoroutineScope(NativeDesktop.mainThread)
        main.launch {
            val scale = contents.scale
            val change = WindowChange((size.width.value * scale).toInt(), (size.height.value * scale).toInt(), place, ownCaption, centred)
            val window = OwnWindow(quit, if (ownCaption) NativeDesktop.captionControls() else null, contents, change)
            val coming = WindowContent(onCloseRequest) { content(window) }
            // Its frame ends before the window changes, as the change draws one itself (Windows).
            contents.prepare(coming, NativeDesktop.contentSize(change)) {
                main.launch {
                    if (!contents.awaits(coming)) return@launch
                    contents.changing()
                    NativeDesktop.change(change)
                    if (!contents.awaits(coming)) return@launch
                    window.arrived(title)
                    contents.arrived()
                }
            }
        }
    }
}

/**
 * Runs a program's own window natively, not the standard frame ([runEditor]): one window titled [title] at [size],
 * wearing [icon], drawing [content] alone, as a project browser that opens before its program's editor, which the same
 * window may then become ([OwnWindow.become]). It is hidden
 * until its first frame is on it, as every window of the host's (docs/window-start.md). It runs the system's event loop
 * on the main thread and returns once the window closes, through [OwnWindow.quit] or the person closing it, which calls
 * [onCloseRequest] first where it is given (that decides whether to quit). Toolkit Symbols is read from
 * `fonts/toolkit-symbols.ttf` beside the program, as [runEditor] reads it.
 */
fun runWindow(
    title: String,
    size: DpSize,
    icon: Painter?,
    onCloseRequest: ((quit: () -> Unit) -> Unit)? = null,
    /** Whether it draws its own title bar where the system lets it ([OwnWindow.controls]); the system's stays where not. */
    ownCaption: Boolean = false,
    /** Whether it opens in the middle of the main screen, where the system lets a program place its window ([NativeDesktop.window]). */
    centred: Boolean = false,
    content: @Composable (OwnWindow) -> Unit,
) {
    // This run claimed from its launcher at once, so a program it starts in turn never takes its splash.
    toolkit.shell.LauncherSplash.launched
    // Every process it starts ends with it, however it ends (toolkit.shell.OwnProcesses).
    toolkit.shell.OwnProcesses.contain()
    programDirectory()?.resolve("fonts/toolkit-symbols.ttf")?.let { font ->
        runCatching { runBlocking { com.isycat.editormodule.host.systemHost.files.read(font) } }.getOrNull()?.let { useSymbolFont(it) }
    }
    var quitting: () -> Unit = {}
    var window: OwnWindow? = null
    lateinit var contents: WindowContents
    contents = WindowContents(WindowContent(onCloseRequest) { content(checkNotNull(window)) })
    NativeDesktop.window(title, size, icon, onCloseRequest = { contents.shown.onCloseRequest?.invoke(quitting) ?: quitting() }, ownCaption = ownCaption, centred = centred) { quit ->
        quitting = quit
        // One for as long as it shows its content, which may become the next from an effect of its own.
        window = remember { OwnWindow(quit, NativeDesktop.controls, contents) }
        contents.Show()
    }
}

/** 0.26.4's [runWindow], kept in the binary for programs built against it. */
@Deprecated("Kept for programs built against 0.26.4", level = DeprecationLevel.HIDDEN)
fun runWindow(
    title: String,
    size: DpSize,
    icon: Painter?,
    onCloseRequest: ((quit: () -> Unit) -> Unit)? = null,
    ownCaption: Boolean = false,
    content: @Composable (OwnWindow) -> Unit,
) = runWindow(title, size, icon, onCloseRequest, ownCaption, centred = false, content)
