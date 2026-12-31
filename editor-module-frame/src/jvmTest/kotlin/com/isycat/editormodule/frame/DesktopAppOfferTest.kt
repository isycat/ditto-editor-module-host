package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.Preferences
import toolkit.ui.EditorTheme
import toolkit.ui.Notice
import toolkit.updates.UpdaterConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A page's offer of the program's desktop app: what each answer keeps, and that it is the window's last notice ([DesktopAppOffer]). */
@OptIn(ExperimentalTestApi::class)
class DesktopAppOfferTest {
    private val kept = Preferences.ofProgram("desktop-app-offer-test-${System.nanoTime()}")
    private var now = 1_000L

    private fun visit() = DesktopAppOffer(UpdaterConfig("isycat/notes"), "Windows", kept) { now }

    @Test
    fun yesAndNeverEndItForGood() {
        for (answer in listOf(DesktopAppOffer::yes, DesktopAppOffer::never)) {
            kept.write("desktop-app.answer", "")
            val offer = visit()
            assertTrue(offer.asking)
            answer(offer)
            assertFalse(offer.asking)
            now += 1000 * DAY
            assertFalse(visit().asking)
        }
    }

    @Test
    fun laterAsksAgainAfterAWeek() {
        visit().later()
        now += 7 * DAY - 1
        assertFalse(visit().asking)
        now += 1
        assertTrue(visit().asking)
    }

    @Test
    fun unansweredItIsAskedAtTheNextVisit() {
        assertTrue(visit().asking)
        assertTrue(visit().asking)
    }

    @Test
    fun itWaitsForOtherNoticesAndYesOpensTheReleases() = runComposeUiTest {
        val state = HostDocuments("Notes", HostExtensions.of(emptyList()), Log(), WindowDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        val opened = ArrayList<String>()
        val offer = visit()
        val links = object : UriHandler { override fun openUri(uri: String) { opened += uri } }
        state.notice = Notice("Something else")
        setContent {
            CompositionLocalProvider(LocalDesktopAppOffer provides offer) {
                EditorTheme {
                    CompositionLocalProvider(LocalUriHandler provides links) {
                        Box(Modifier.size(1000.dp, 600.dp)) { HostScreen(state, EditorProgram("notes", "Notes", start = { Box(Modifier.fillMaxSize()) }), null, {}) }
                    }
                }
            }
        }
        onNodeWithText(QUESTION).assertDoesNotExist()
        state.notice = null
        waitForIdle()
        onNodeWithText(QUESTION).assertExists()
        onNodeWithText("omg yes!").performClick()
        waitForIdle()
        onNodeWithText(QUESTION).assertDoesNotExist()
        assertEquals(listOf("https://github.com/isycat/notes/releases/latest"), opened)
    }

    private companion object {
        const val QUESTION = "We strongly recommend the native Notes app for Windows. Get it?"
        const val DAY = 24 * 60 * 60 * 1000L
    }
}
