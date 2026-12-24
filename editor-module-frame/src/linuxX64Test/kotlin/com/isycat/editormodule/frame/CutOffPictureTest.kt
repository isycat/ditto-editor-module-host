package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** An X server with no compositing manager keeps nothing of a window that lies past the screen's edge: its picture has it all the same. */
class CutOffPictureTest {
    @Test
    fun aWindowPartlyOffTheScreenHasAWholePictureAndKeepsTheKeyboard() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var focused = false
        runWindow("Cut off", DpSize(400.dp, 300.dp), null, place = WindowPlace(-150, 100, 400, 300)) { window ->
            focused = LocalWindowInfo.current.isWindowFocused
            Box(Modifier.fillMaxSize().background(Color.Blue)) { Box(Modifier.size(100.dp).background(Color.Red)) }
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        delay(500)
                        assertTrue(window.place()!!.x < 0, "it is partly off the screen: ${window.place()}")
                        repeat(2) {
                            val picture = window.capture()
                            assertEquals(Color.Red, Color(picture.getColor(10, 10)), "what is off the screen")
                            assertEquals(Color.Blue, Color(picture.getColor(picture.width - 10, 200)), "what is on it")
                            delay(200)
                            assertTrue(focused, "it keeps the keyboard")
                        }
                    } catch (thrown: Throwable) {
                        failure = thrown
                    } finally {
                        endWindow(window.quit)
                    }
                }
            }
        }
        failure?.let { throw it }
    }

}
