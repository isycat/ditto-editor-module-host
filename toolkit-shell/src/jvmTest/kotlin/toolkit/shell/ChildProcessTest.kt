package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** On the JVM a child reads what it is sent and writes it back; its exit is read; a program that is not there does not start. */
class ChildProcessTest {
    private val windows = System.getProperty("os.name").startsWith("Windows")

    @Test
    fun aChildWritesBackWhatItIsSentAndItsExitIsRead() {
        val child = assertNotNull(ChildProcess.start(if (windows) listOf("findstr", "^") else listOf("cat")))
        child.write("one line\n".encodeToByteArray())
        child.closeInput()
        val buffer = ByteArray(64)
        val n = child.read(buffer)
        assertEquals("one line", buffer.decodeToString(0, n).trim())
        assertEquals(0, child.waitFor())
        assertEquals(0, child.exitCode)
        child.close()
    }

    @Test
    fun aProgramThatIsNotThereDoesNotStart() {
        assertNull(ChildProcess.start(listOf("ditto-no-such-program-anywhere")))
    }
}
