package toolkit.ui.host

import org.junit.Assume
import org.lwjgl.system.JNI
import org.lwjgl.system.windows.WindowsLibrary
import toolkit.lwjgl.LwjglSetup
import toolkit.pictures.PictureHandles
import toolkit.pictures.SharedPictures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** A picture's Windows handles are taken once, open for as long as it may be shown again, and closed once. */
class ImportedHandlesTest {
    @Test
    fun theHandlesStayOpenUntilThePictureNeverComesAgain() {
        Assume.assumeTrue("Windows' handles", System.getProperty("os.name").startsWith("Windows"))
        LwjglSetup.ensure()
        val createEvent = WindowsLibrary("kernel32").getFunctionAddress("CreateEventW")
        fun event(): Long = JNI.invokePPP(0L, 0, 0, 0L, createEvent).also { assertNotEquals(0L, it) }
        val events = SharedPictures.Handles(event(), event(), event())
        val picture = object : SharedPictures.Picture {
            override val width = 1
            override val height = 1
            override val memorySize = 4L
            override var retired = false
            var taken = 0
            override fun takeHandles() = events.also { taken++ }
        }
        // A handle is the same object as itself for as long as it is open.
        fun open() = longArrayOf(events.memory, events.ready, events.done).map { WindowsHandles.same(it, it) }
        assertFalse(WindowsHandles.same(events.memory, events.ready))
        val kept = PictureHandles(WindowsHandles)
        repeat(3) {
            assertEquals(events.memory, kept.of(picture).memory)
            kept.letGo(picture)
            assertEquals(listOf(true, true, true), open(), "after view $it")
        }
        assertEquals(1, picture.taken)
        assertTrue(kept.sweep())
        picture.retired = true
        assertFalse(kept.sweep())
        assertEquals(listOf(false, false, false), open())
    }
}
