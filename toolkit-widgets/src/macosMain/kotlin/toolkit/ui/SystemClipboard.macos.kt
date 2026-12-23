package toolkit.ui

import platform.AppKit.NSPasteboard
import platform.AppKit.NSPasteboardTypeString
import platform.AppKit.NSPasteboardURLReadingFileURLsOnlyKey
import platform.Foundation.NSURL
import toolkit.files.FilePath

// The general pasteboard, AppKit's clipboard, which Compose's text on macOS uses too.
internal actual fun clipboardText(): String? = NSPasteboard.generalPasteboard.stringForType(NSPasteboardTypeString)

@OptIn(kotlinx.cinterop.BetaInteropApi::class)
internal actual fun clipboardFiles(): List<FilePath> =
    NSPasteboard.generalPasteboard.readObjectsForClasses(listOf(NSURL.`class`()!!), mapOf<Any?, Any?>(NSPasteboardURLReadingFileURLsOnlyKey to true))
        .orEmpty().mapNotNull { (it as? NSURL)?.path?.let(FilePath::of) }

internal actual fun putClipboardText(text: String) {
    val pasteboard = NSPasteboard.generalPasteboard
    pasteboard.clearContents()
    pasteboard.setString(text, NSPasteboardTypeString)
}
