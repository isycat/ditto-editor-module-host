@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.frame.x11keys.test_press
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.ui.FilePicker
import toolkit.ui.FilesInWindow
import toolkit.ui.LocalFilesInWindow
import toolkit.ui.LocalFileDialogs
import toolkit.ui.WindowFileDialogs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A native window's own file picker answered with keys as the X server sends them, the keyboard its own as it opens. */
class PickerKeysWindowTest {
    @Test
    fun aFileIsChosenWithTheKeyboard() {
        val directory = Disk.temporaryDirectory("picker-keys")
        for (name in listOf("ash.plant", "birch.plant")) Disk.write(directory.resolve(name), byteArrayOf(1))
        var failure: Throwable? = null
        var chosen: FilePath? = null
        var id = 0L
        ComposeNativeFrames().window("Picker", DpSize(900.dp, 600.dp), null, {}, { id = it.id.toLong() }) { quit ->
            CompositionLocalProvider(LocalFilesInWindow provides FilesInWindow()) {
                WindowFileDialogs {
                    Box(Modifier.fillMaxSize())
                    val picker = LocalFileDialogs.current as FilePicker
                    LaunchedEffect(Unit) {
                        try {
                            coroutineScope {
                                val answer = async { picker.openFile("Open a plant", directory, listOf("*.plant"), "Plants") }
                                withTimeout(20_000) { while ("birch" !in picker.state) delay(10) }
                                // Its field takes the keyboard in the frames after its rows show.
                                delay(300)
                                for (key in listOf("Down", "Down", "Return")) assertTrue(test_press(id.toULong(), key, 0, 0) != 0, "sent")
                                chosen = withTimeout(20_000) { answer.await() }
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
        for (name in listOf("ash.plant", "birch.plant")) Disk.delete(directory.resolve(name))
        Disk.delete(directory)
        failure?.let { throw it }
        assertEquals("birch.plant", chosen?.name)
    }
}
