@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSDragOperation
import platform.AppKit.NSDragOperationCopy
import platform.AppKit.NSDragOperationNone
import platform.AppKit.NSDraggingContext
import platform.AppKit.NSDraggingItem
import platform.AppKit.NSDraggingSession
import platform.AppKit.NSDraggingSourceProtocol
import platform.AppKit.NSEvent
import platform.AppKit.NSImage
import platform.AppKit.NSPasteboardWritingProtocol
import platform.AppKit.NSScreen
import platform.AppKit.NSView
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowStyleMaskBorderless
import platform.AppKit.beginDraggingSessionWithItems
import platform.Foundation.NSMakeRect
import platform.Foundation.NSMakeSize
import platform.Foundation.NSPoint
import platform.Foundation.NSURL
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.ui.FilePicker
import toolkit.ui.FilesInWindow
import toolkit.ui.LocalFileDialogs
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Files dragged with the mouse onto a native window on macOS go to the document in front where it takes them, and open otherwise (EDITOR-159). */
class DocumentDropsMacTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private class Album(private val note: EditorDocument) : EditorDocument by note {
        val given = mutableListOf<FilePath>()
        override val dropPatterns = listOf("*.png")
        override fun dropped(files: List<FilePath>): Boolean = given.addAll(files)
    }

    /** Where files are dragged from, as a Finder window: a press moved in it drags [files], and [came] is what came of it. */
    private class Source : NSView(NSMakeRect(0.0, 0.0, 160.0, 160.0)), NSDraggingSourceProtocol {
        var files = emptyList<FilePath>()
        var came: NSDragOperation? = null
        private var dragging = false

        override fun acceptsFirstMouse(event: NSEvent?) = true

        override fun mouseDown(event: NSEvent) {}

        override fun mouseDragged(event: NSEvent) {
            if (dragging) return
            dragging = true
            val items = files.map { file ->
                NSDraggingItem(NSURL.fileURLWithPath(file.text) as NSPasteboardWritingProtocol).also { it.setDraggingFrame(NSMakeRect(60.0, 60.0, 32.0, 32.0), contents = NSImage(NSMakeSize(32.0, 32.0))) }
            }
            beginDraggingSessionWithItems(items, event, this)
        }

        override fun draggingSession(session: NSDraggingSession, sourceOperationMaskForDraggingContext: NSDraggingContext): NSDragOperation = NSDragOperationCopy

        override fun draggingSession(session: NSDraggingSession, endedAtPoint: CValue<NSPoint>, operation: NSDragOperation) {
            dragging = false
            came = operation
        }
    }

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s")
    }

    /** Drags [files] with the left button from [source]'s window to [to]; what the drag came to. */
    private suspend fun drag(source: Source, to: IntOffset, vararg files: FilePath): NSDragOperation {
        source.files = files.toList()
        source.came = null
        val from = IntOffset(SOURCE.x + 80, SOURCE.y + 80)
        TestMouse.put(from)
        delay(200)
        TestMouse.left(true)
        try {
            delay(100)
            for (step in 1..20) {
                TestMouse.drag(IntOffset(from.x + (to.x - from.x) * step / 20, from.y + (to.y - from.y) * step / 20))
                delay(30)
            }
            delay(300)
        } finally {
            TestMouse.left(false)
        }
        waitFor("end of the drag") { source.came != null }
        return source.came!!
    }

    @Test
    fun aPictureGoesToTheDocumentInFrontAndANoteOpens() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        val directory = Disk.temporaryDirectory("document drops")
        val picture = directory.resolve("white cat.png").also { Disk.write(it, byteArrayOf(1)) }
        val note = directory.resolve("Trip.note").also { Disk.write(it, "note: trip".encodeToByteArray()) }
        val state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(NativeDesktop.mainThread), platform = testPlatform())
        state.new(NoteModule.NoteType)
        val album = Album(state.front!!).also(state::show)
        val keys = InputRouter(state, TextFocus()) {}
        val source = Source()
        var failure: Throwable? = null
        var done = false
        runWindow("Drops", DpSize(600.dp, 400.dp), null, place = WindowPlace(60, 60, 600, 400), files = FilesInWindow()) { window ->
            EditorWindow(state, EditorProgram("notes", "Notes") {}, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {})
            val picker = LocalFileDialogs.current as FilePicker
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    var from: NSWindow? = null
                    try {
                        val high = (NSScreen.screens.first() as NSScreen).frame.useContents { size.height }
                        from = NSWindow(NSMakeRect(SOURCE.x.toDouble(), high - SOURCE.y - 160, 160.0, 160.0), NSWindowStyleMaskBorderless, NSBackingStoreBuffered, false)
                        from.releasedWhenClosed = false
                        from.contentView = source
                        from.orderFrontRegardless()
                        delay(1000)
                        val over = IntOffset(360, 300)
                        assertEquals(NSDragOperationCopy, drag(source, over, picture), "the document takes it")
                        assertEquals(listOf(picture.name), album.given.map { it.name })
                        assertTrue(Disk.read(album.given.single()).size == 1, "the file itself: ${album.given}")
                        assertEquals(null, state.problem)
                        assertEquals(NSDragOperationNone, drag(source, IntOffset(SOURCE.x + 140, SOURCE.y + 140), picture), "let go beside the window, where the desktop would take it, on its own source")
                        assertEquals(1, album.given.size)
                        val asked = launch { picker.openFile("Open a note", directory, listOf("*.note"), "Notes") }
                        waitFor("the file picker") { picker.showing }
                        assertEquals(NSDragOperationNone, drag(source, over, picture), "nothing behind the file picker takes it")
                        picker.cancel()
                        asked.join()
                        assertEquals(1, album.given.size)
                        assertEquals(NSDragOperationCopy, drag(source, over, note, picture), "the program opens it")
                        waitFor("the note") { state.front?.title == "Trip.note" }
                        assertEquals(1, album.given.size, "a picture dropped with a note is the note's")
                        done = true
                    } catch (thrown: Throwable) {
                        failure = thrown
                    } finally {
                        from?.close()
                        endWindow(window.quit)
                    }
                }
            }
        }
        for (file in listOf(picture, note, directory)) Disk.delete(file)
        failure?.let { throw it }
        assertTrue(done, "the test ran to its end")
    }

    private companion object {
        /** Its window's left and top, from the screen's: right of the program's. */
        val SOURCE = IntOffset(720, 80)
    }
}
