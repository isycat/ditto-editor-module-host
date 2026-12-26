@file:OptIn(kotlinx.cinterop.BetaInteropApi::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.AppKit.NSBitmapImageRep
import platform.AppKit.NSPasteboard
import platform.AppKit.NSPasteboardTypeFileURL
import platform.AppKit.NSPasteboardTypePNG
import platform.AppKit.NSPasteboardTypeString
import platform.AppKit.NSPasteboardTypeTIFF
import platform.Foundation.NSData
import platform.Foundation.create
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A copied picture read from a pasteboard of the test's own: the clipboard of whoever uses the machine is left alone. */
class MacClipboardPictureTest {
    private val png = Bitmap().run {
        allocN32Pixels(3, 2)
        erase(0xff3366cc.toInt())
        Image.makeFromBitmap(this).encodeToData(EncodedImageFormat.PNG)!!.bytes
    }
    private val data = png.usePinned { NSData.create(bytes = it.addressOf(0), length = png.size.toULong()) }
    private val tiff = NSBitmapImageRep.imageRepWithData(data)!!.TIFFRepresentation!!

    @Test
    fun aPngIsReadAsItIs() = withPasteboard {
        setData(tiff, NSPasteboardTypeTIFF)
        setData(data, NSPasteboardTypePNG)
        assertContentEquals(png, picture())
    }

    @Test
    fun aTiffIsMadeIntoAPng() = withPasteboard {
        setData(tiff, NSPasteboardTypeTIFF)
        val read = assertNotNull(picture())
        assertContentEquals(png.copyOf(8), read.copyOf(8), "a PNG's first bytes")
        val image = Image.makeFromEncoded(read)
        assertEquals(3 to 2, image.width to image.height)
    }

    @Test
    fun aCopiedFilesIconAndTextAreNoPicture() {
        withPasteboard {
            setString("file:///tmp/a.txt", NSPasteboardTypeFileURL)
            setData(tiff, NSPasteboardTypeTIFF)
            assertNull(picture())
        }
        withPasteboard {
            setString("text", NSPasteboardTypeString)
            assertNull(picture())
        }
    }

    private fun withPasteboard(test: NSPasteboard.() -> Unit) {
        val pasteboard = NSPasteboard.pasteboardWithUniqueName()
        pasteboard.clearContents()
        try {
            pasteboard.test()
        } finally {
            pasteboard.releaseGlobally()
        }
    }
}
