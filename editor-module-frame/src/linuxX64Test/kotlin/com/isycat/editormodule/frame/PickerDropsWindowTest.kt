@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.frame.x11keys.test_drop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.ui.FilePicker
import toolkit.ui.FilesInWindow
import toolkit.ui.LocalFileDialogs
import toolkit.ui.LocalFilesInWindow
import toolkit.ui.WindowFileDialogs
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import com.isycat.editormodule.Carried
import com.isycat.editormodule.CarryTarget
import com.isycat.editormodule.DropEffect
import com.isycat.editormodule.LetGo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What takes every file let go on it, into [files]. */
private fun taking(files: MutableList<FilePath>) = object : CarryTarget {
    override fun over(what: Carried, at: Offset) = DropEffect.COPY
    override fun left() = Unit
    override fun dropped(what: LetGo, at: Offset): Boolean = files.addAll(what.files)
}

/** Files dropped from another program on a native window whose file picker shows, over a window that opens files dropped on it. */
class PickerDropsWindowTest {
    @Test
    fun aFileDroppedOnThePickerShowsWhereItIs() {
        val start = Disk.temporaryDirectory("picker-drops-start")
        val other = Disk.temporaryDirectory("picker-drops-other")
        val file = other.resolve("white birch.plant")
        Disk.write(file, byteArrayOf(1))
        var failure: Throwable? = null
        val opened = ArrayList<FilePath>()
        var id = 0L
        suspend fun drop() = withContext(Dispatchers.Default) { test_drop(id.toULong(), 450, 300, "file://${file.toString().replace(" ", "%20")}\r\n") }
        ComposeNativeFrames().window("Picker", DpSize(900.dp, 600.dp), null, {}, { id = it.id.toLong() }) { quit ->
            CompositionLocalProvider(LocalFilesInWindow provides FilesInWindow()) {
                WindowFileDialogs {
                    Box(Modifier.fillMaxSize().filesCarried(remember { taking(opened) }))
                    val picker = LocalFileDialogs.current as FilePicker
                    LaunchedEffect(Unit) {
                        try {
                            coroutineScope {
                                val answer = async { picker.openFile("Open a plant", start, listOf("*.plant"), "Plants") }
                                withTimeout(20_000) { while (start.name !in picker.state || "being read" in picker.state) delay(10) }
                                delay(300)
                                assertEquals(1, drop(), "the picker takes it")
                                runCatching { withTimeout(5_000) { while (file.name !in picker.state) delay(10) } }
                                assertTrue(file.name in picker.state && opened.isEmpty(), "the picker shows ${picker.state}; the window behind opened $opened")
                                picker.cancel()
                                answer.await()
                                delay(300)
                                assertEquals(1, drop(), "the window takes it")
                                assertEquals(listOf(file), opened, "with the picker gone")
                            }
                        } catch (thrown: Throwable) {
                            failure = thrown
                        } finally {
                            quit()
                        }
                    }
                }
            }
        }
        Disk.delete(file)
        for (directory in listOf(start, other)) Disk.delete(directory)
        failure?.let { throw it }
    }
}
