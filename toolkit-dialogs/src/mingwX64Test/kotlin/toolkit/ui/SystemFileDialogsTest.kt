package toolkit.ui

import androidx.compose.ui.util.DesktopNativeMainThread
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import platform.posix.getenv
import platform.windows.FindWindowW
import platform.windows.IDCANCEL
import platform.windows.IsWindow
import platform.windows.PostMessageW
import platform.windows.WM_COMMAND
import toolkit.files.Disk
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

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

    @Test
    fun aDialogOpensInTheDirectoryItIsGiven() {
        val directory = Disk.temporaryDirectory("dialogs opens in")
        val within = directory.resolve("plants/trees")
        Disk.makeDirectories(within)
        for (given in listOf(directory, within, checkNotNull(Disk.roots().firstOrNull { directory.startsWith(it) }))) {
            assertEquals(given, SystemFileDialogs.opensIn(given))
        }
        assertNull(SystemFileDialogs.opensIn(directory.resolve("gone")))
        for (made in listOf(within, directory.resolve("plants"), directory)) Disk.delete(made)
    }

    /**
     * Windows' own Save dialog for a new file, in the home directory and with no directory at all: it opens over nothing,
     * and cancelled it chooses nothing (CODE-5).
     */
    @OptIn(ExperimentalCoroutinesApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class, ExperimentalForeignApi::class)
    @Test
    fun aNewFilesSaveOpensAndIsCancelled() {
        for (suggested in listOf(FilePath.of(getenv("USERPROFILE")!!.toKString()).resolve("Untitled-1"), FilePath.of("Untitled-1"))) {
            var answered = false
            var chosen: FilePath? = null
            GlobalScope.launch(Dispatchers.Unconfined) {
                chosen = SystemFileDialogs.saveFile("toolkit-dialogs test", suggested, emptyList(), "")
                answered = true
            }
            // The dialog holds this thread until it is closed, so another one cancels it.
            val cancel = GlobalScope.async(Dispatchers.Default) {
                withTimeoutOrNull(60.seconds) {
                    var dialog = FindWindowW("#32770", "toolkit-dialogs test")
                    while (dialog == null) {
                        delay(100)
                        dialog = FindWindowW("#32770", "toolkit-dialogs test")
                    }
                    while (IsWindow(dialog) != 0) {
                        PostMessageW(dialog, WM_COMMAND.convert(), IDCANCEL.convert(), 0)
                        delay(100)
                    }
                    true
                }
            }
            while (!answered) DesktopNativeMainThread.runs()
            assertNull(chosen)
            assertEquals(true, runBlocking { cancel.await() }, "the dialog of $suggested was seen")
        }
    }
}
