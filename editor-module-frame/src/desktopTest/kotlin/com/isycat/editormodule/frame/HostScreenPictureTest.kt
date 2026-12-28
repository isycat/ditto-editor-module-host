package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostPlatform
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.InterfaceLook
import toolkit.ui.WindowControls
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The standard look's window, title bar and buttons included, with a note open, drawn on the CPU at a set size, scale
 * and frame time: the JVM's and the native program's pictures (`host-screen-<target>`) are the same pixels where the
 * frame draws the same on both (`:editor-module-frame:nativePicture`, part of `check`, compares them on the system the build runs on;
 * docs/editor-module-native.md).
 */
class HostScreenPictureTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private val controls = object : WindowControls {
        override val maximised = false
        override fun minimise() {}
        override fun toggleMaximised() {}
        override fun move() {}
    }

    @Test
    fun theWindowDrawsTheSameOnEveryTarget() {
        val platform = testPlatform()
        val state = HostDocuments(
            "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = platform,
        )
        val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }
        val pictures = pictureDirectory()
        val note = pictures.resolve("Shopping.note")
        runBlocking {
            platform.files.makeDirectories(pictures)
            platform.files.write(note, "note: eggs milk".encodeToByteArray())
        }
        state.open(note)
        // As the frame says for each window it opens: a test before this one may have opened a narrow one, in this process.
        InterfaceLook.opens((WIDTH / SCALE).dp)
        val scene = ImageComposeScene(WIDTH, HEIGHT, Density(SCALE)) {
            EditorTheme { Box(Modifier.fillMaxSize()) { HostScreen(state, program, controls, onSearch = {}) } }
        }
        try {
            // Twice, as a window draws its first frames: what the first composition laid out, then drawn as settled.
            scene.render(0L)
            val image = scene.render(0L)
            val pixels = Bitmap.makeFromImage(image).readPixels()!!
            assertTrue(pixels.any { it != pixels[0] }, "the window drew something")
            runBlocking {
                platform.files.write(pictures.resolve("host-screen-$TARGET.rgba"), pixels)
                platform.files.write(pictures.resolve("host-screen-$TARGET.png"), image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        } finally {
            scene.close()
        }
    }

    private companion object {
        const val WIDTH = 2200
        const val HEIGHT = 1280
        const val SCALE = 2f
    }
}

/** The target the test runs on, which names its picture. */
internal expect val TARGET: String

/** Where the pictures go: the build's, given by the test's task. */
internal expect fun pictureDirectory(): FilePath

/** The system's files, read at once on the test's thread. */
internal expect fun testPlatform(): HostPlatform
