@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.test.Test
import kotlin.test.assertTrue

/** A window that becomes another shows the old content or the new one at every moment, as the X server has its pixels. */
class NothingBlankTest {
    @Volatile
    private var over = false

    @Volatile
    private var ended = false

    /** Whether the old content was seen on the screen, from when on it is watched: on a busy machine its first frame may come late. */
    @Volatile
    private var watched = false

    /** Whether the new content was seen on the screen. */
    @Volatile
    private var arrived = false

    @Test
    fun theOldContentStaysUntilTheNewOneIsThere() {
        // The colours where the old window's content stood, as they came.
        val watching = CoroutineScope(Dispatchers.Default).async {
            val colours = ArrayList<Int>()
            while (!over) {
                // None before the window opens; and between two looks a resize may take the window from under one.
                val picture = runCatching { NativeDesktop.captureWindow() }.getOrNull() ?: continue
                val colour = picture.getColor(200, 150)
                if (colour == Color.Red.toArgb()) watched = true
                if (watched && colours.lastOrNull() != colour) colours += colour
                if (colour == Color.Blue.toArgb()) arrived = true
            }
            ended = true
            colours
        }
        runWindow("Browser", DpSize(400.dp, 300.dp), null) { window ->
            Box(Modifier.fillMaxSize().background(Color.Red))
            LaunchedEffect(Unit) {
                withTimeoutOrNull(10_000) { while (!watched) delay(5) }
                delay(100)
                window.become("Editor", DpSize(900.dp, 600.dp)) { editor ->
                    Box(Modifier.fillMaxSize().background(Color.Blue))
                    LaunchedEffect(Unit) {
                        // Its effects run before it shows ([OwnWindow.seen]), on a busy machine long before.
                        withTimeoutOrNull(10_000) { while (!arrived) delay(5) }
                        delay(500)
                        over = true
                        while (!ended) delay(5)
                        editor.quit()
                    }
                }
            }
        }
        val seen = runBlocking { watching.await() }
        // A native test's failure reaches the build's log without its message.
        println("NothingBlankTest saw ${seen.map { it.toUInt().toString(16) }}")
        assertTrue(seen == listOf(Color.Red.toArgb(), Color.Blue.toArgb()), "red, then blue, and nothing else: ${seen.map { it.toUInt().toString(16) }}")
    }
}
