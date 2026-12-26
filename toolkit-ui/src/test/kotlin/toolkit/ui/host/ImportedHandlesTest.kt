package toolkit.ui.host

import org.junit.Assume
import org.lwjgl.system.JNI
import org.lwjgl.system.windows.WindowsLibrary
import toolkit.lwjgl.LwjglSetup
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** A handle OpenGL has imported is closed by the program. */
class ImportedHandlesTest {
    @Test
    fun closesTheHandle() {
        Assume.assumeTrue("Windows' handles", System.getProperty("os.name").startsWith("Windows"))
        LwjglSetup.ensure()
        val createEvent = WindowsLibrary("kernel32").getFunctionAddress("CreateEventW")
        val event = JNI.invokePPP(0L, 0, 0, 0L, createEvent)
        assertNotEquals(0L, event)
        assertTrue(ImportedHandles.close(event))
    }
}
