package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.DpSize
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
) {
    /** Colours the system's frame of the window: [caption] under its edges, with [text] and [border], where it takes colours. */
    fun colourFrame(caption: Color, text: Color, border: Color) = NativeDesktop.colourFrame(caption, text, border)

    /** How long ago the process started, in milliseconds, by the system's own record of it. */
    fun millisSinceStart(): Long = NativeDesktop.millisSinceStart()
}

/**
 * Runs a program's own window natively, not the standard frame ([runEditor]): one window titled [title] at [size],
 * wearing [icon], drawing [content] alone, as a project browser that opens before its program's editor. It is hidden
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
    NativeDesktop.window(title, size, icon, onCloseRequest = { onCloseRequest?.invoke(quitting) ?: quitting() }, ownCaption = ownCaption, centred = centred) { quit ->
        quitting = quit
        content(OwnWindow(quit, NativeDesktop.controls))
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
