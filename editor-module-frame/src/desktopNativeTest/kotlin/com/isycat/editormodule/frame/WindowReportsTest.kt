package com.isycat.editormodule.frame

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.Density
import toolkit.bugs.BugSource
import toolkit.ui.CrashShown
import toolkit.ui.EditorTheme
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** F12's card and the crash notice in a program's own window ([rememberWindowReports]), as [runEditor]'s has them. */
@OptIn(InternalComposeUiApi::class)
class WindowReportsTest {
    private val source = BugSource("browser", "1", "Browser")

    @AfterTest
    fun noCrash() {
        FoundCrash.crash = null
    }

    /** A window of the program's own, with what a test does in it. */
    private class Window(source: BugSource?, crashes: Boolean = true) {
        lateinit var reports: WindowReports
        private var time = 0L
        private val scene = ImageComposeScene(900, 600, Density(1f)) {
            EditorTheme {
                val focus = remember { FocusRequester() }
                reports = rememberWindowReports(crashes, { source }) { org.jetbrains.skia.Bitmap().apply { allocN32Pixels(40, 30) } }
                Box(Modifier.fillMaxSize().onPreviewKeyEvent { reports.key(it) }.focusRequester(focus).focusable()) { reports.Show() }
                LaunchedEffect(Unit) { focus.requestFocus() }
            }
        }

        init {
            frames()
        }

        fun frames() = repeat(6) { scene.render(time).close(); time += 16_000_000 }

        fun picture(): ByteArray {
            // Past the end of whatever fades in.
            time += 2_000_000_000
            frames()
            val image = scene.render(time)
            return org.jetbrains.skia.Bitmap().run { allocN32Pixels(image.width, image.height); check(image.readPixels(this)); checkNotNull(readPixels()) }.also { image.close() }
        }

        fun press(key: Key) {
            scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
            scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
            frames()
        }

        fun close() = scene.close()
    }

    private fun window(source: BugSource? = this.source, crashes: Boolean = true, test: Window.() -> Unit) {
        val window = Window(source, crashes)
        try {
            window.test()
        } finally {
            window.close()
        }
    }

    private fun crash(seen: () -> Unit = {}) = NativeCrash(CrashShown("2026-12-23 11:00:00", "a write to address 0", "/reports/1", others = 0), files = { emptyMap() }, seen = seen)

    @Test
    fun f12OpensTheCard() {
        FoundCrash.crash = null
        window {
            press(Key.F12)
            assertNotNull(reports.reporter.draft)
            press(Key.Escape)
            assertNull(reports.reporter.draft)
        }
        window(source = null) {
            press(Key.F12)
            assertNull(reports.reporter.draft, "a program that files no reports has the key for its own")
        }
    }

    @Test
    fun theLastCrashIsShownUntilItIsPutAway() {
        FoundCrash.crash = null
        lateinit var none: ByteArray
        window { none = picture() }
        var seen = 0
        FoundCrash.crash = crash { seen++ }
        window(crashes = false) { assertContentEquals(none, picture(), "a check's run shows none") }
        window {
            assertFalse(none.contentEquals(picture()), "the notice shows")
            assertEquals(0, seen, "not put away by being shown")
            press(Key.Escape)
            assertEquals(1, seen)
            assertContentEquals(none, picture())
        }
        // The content the window becomes next, as an editor after its project browser.
        window { assertContentEquals(none, picture(), "put away once for the whole program") }
    }
}
