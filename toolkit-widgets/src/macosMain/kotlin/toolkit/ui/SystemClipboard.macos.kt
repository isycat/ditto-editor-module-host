package toolkit.ui

import platform.AppKit.NSPasteboard
import platform.AppKit.NSPasteboardTypeString

// The general pasteboard, AppKit's clipboard, which Compose's text on macOS uses too.
internal actual fun clipboardText(): String? = NSPasteboard.generalPasteboard.stringForType(NSPasteboardTypeString)

internal actual fun putClipboardText(text: String) {
    val pasteboard = NSPasteboard.generalPasteboard
    pasteboard.clearContents()
    pasteboard.setString(text, NSPasteboardTypeString)
}
