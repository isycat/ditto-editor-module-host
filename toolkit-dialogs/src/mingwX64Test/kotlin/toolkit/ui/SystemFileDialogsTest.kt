package toolkit.ui

import androidx.compose.ui.util.DesktopNativeMainThread
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A dialog's modal loop runs from the event loop's queue, never inside the work that asked for it (a click): there its
 * own messages run that work's dispatcher again, which ended the program (Open directory, 12-13).
 */
class SystemFileDialogsTest {
    @OptIn(ExperimentalCoroutinesApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class)
    @Test
    fun aDialogWaitsForTheEventLoop() {
        val ran = ArrayList<String>()
        // The click's work, run here and now, as Compose runs a click's.
        GlobalScope.launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            ran += "asked"
            ran += SystemFileDialogs.fromMainLoop { "shown" }
        }
        ran += "click handled"
        assertEquals(listOf("asked", "click handled"), ran)
        while (DesktopNativeMainThread.hasWork) DesktopNativeMainThread.runs()
        assertTrue("shown" in ran, "$ran")
        assertEquals(listOf("asked", "click handled", "shown"), ran)
    }
}
