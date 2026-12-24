package com.isycat.editormodule.frame

import androidx.compose.ui.semantics.SemanticsOwner
import org.jetbrains.skia.Bitmap

/**
 * One of a native program's open windows but its main one, as [OwnWindow.others] tells them: a panel's, one of tabs
 * dragged out, or a dialog. Asked on the main thread, outside a frame, as from an effect after a frame was drawn.
 */
class WindowBeside internal constructor(private val open: OpenWindow) {
    /** As its system shows it. Every window of tabs has the main window's: [shows] tells them apart. */
    val title: String get() = open.title

    /**
     * What it is there for: the panel ([com.isycat.editormodule.host.Docks.detached]), or the window of tabs
     * ([com.isycat.editormodule.host.HostDocuments.windows]); null of a dialog.
     */
    val shows: Any? get() = (open as? OpenBeside)?.shows

    /** Where it stands, its frame included; null where the system does not say, or it closed. */
    fun place(): WindowPlace? = open.window?.place()

    /** Brings it before the program's other windows, with the keyboard, as its system gets to it: a moment later. */
    fun raise() {
        open.raise()
    }

    /**
     * Its picture as it is now, its child views in it, in device pixels, as [OwnWindow.capture] takes the main window's.
     * It fails where there is none: once it closed, and on X11 while a part of it is off the screen. X11 without a
     * compositing manager, as a test's display is, has in it what other windows cover of it: [raise] it first there.
     */
    fun capture(): Bitmap = checkNotNull(open.window) { "the window \"$title\" is closed" }.capture()

    /** Its texts, as [OwnWindow.texts] tells the main window's; none once it closed. */
    fun texts(): List<ShownText> = StagedHand.window(open)?.texts().orEmpty()

    /** Its interface's semantics, as [OwnWindow.semanticsOwners] are the main window's; none once it closed. */
    val semanticsOwners: List<SemanticsOwner> get() = StagedHand.window(open)?.semanticsOwners.orEmpty()

    /** A staged hand on it, as [OwnWindow.stagedInput]'s on the main window. */
    fun stagedInput(): StagedInput = StagedInput { StagedHand.window(open) }
}
