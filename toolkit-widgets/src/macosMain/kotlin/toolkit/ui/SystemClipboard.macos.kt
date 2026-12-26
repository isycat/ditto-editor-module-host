package toolkit.ui

import kotlinx.cinterop.readBytes
import platform.AppKit.NSBitmapImageFileType
import platform.AppKit.NSBitmapImageRep
import platform.AppKit.NSPasteboard
import platform.AppKit.NSPasteboardTypeFileURL
import platform.AppKit.NSPasteboardTypePNG
import platform.AppKit.NSPasteboardTypeString
import platform.AppKit.NSPasteboardTypeTIFF
import platform.AppKit.NSPasteboardURLReadingFileURLsOnlyKey
import platform.AppKit.representationUsingType
import platform.Foundation.NSURL
import toolkit.files.FilePath

// The general pasteboard, AppKit's clipboard, which Compose's text on macOS uses too.
internal actual fun clipboardText(): String? = NSPasteboard.generalPasteboard.stringForType(NSPasteboardTypeString)

@OptIn(kotlinx.cinterop.BetaInteropApi::class)
internal actual fun clipboardFiles(): List<FilePath> =
    NSPasteboard.generalPasteboard.readObjectsForClasses(listOf(NSURL.`class`()!!), mapOf<Any?, Any?>(NSPasteboardURLReadingFileURLsOnlyKey to true))
        .orEmpty().mapNotNull { (it as? NSURL)?.path?.let(FilePath::of) }

internal actual fun clipboardPicture(): ByteArray? = NSPasteboard.generalPasteboard.picture()

// A PNG as it is; what AppKit's own programs copy, a TIFF, made into one. Files copied in Finder bring their icon as a
// TIFF, which is not what was copied.
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
internal fun NSPasteboard.picture(): ByteArray? {
    val png = dataForType(NSPasteboardTypePNG) ?: if (types.orEmpty().contains(NSPasteboardTypeFileURL)) null else {
        dataForType(NSPasteboardTypeTIFF)?.let(NSBitmapImageRep::imageRepWithData)
            ?.representationUsingType(NSBitmapImageFileType.NSBitmapImageFileTypePNG, emptyMap<Any?, Any?>())
    }
    return png?.bytes?.readBytes(png.length.toInt())
}

internal actual fun putClipboardText(text: String) {
    val pasteboard = NSPasteboard.generalPasteboard
    pasteboard.clearContents()
    pasteboard.setString(text, NSPasteboardTypeString)
}
