package toolkit.shell

import kotlin.experimental.ExperimentalNativeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import toolkit.files.FilePath

/** A child reads what it is sent and writes it back, in its directory with its environment; its exit is read; ending it ends it. */
@OptIn(ExperimentalNativeApi::class)
class ChildProcessTest {
    private val windows = Platform.osFamily == OsFamily.WINDOWS

    private fun shell(script: String) = if (windows) listOf("cmd", "/d", "/c", script) else listOf("/bin/sh", "-c", script)

    private fun ChildProcess.allOutput(): String {
        val out = StringBuilder()
        val buffer = ByteArray(64)
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            out.append(buffer.decodeToString(0, n))
        }
        return out.toString()
    }

    @Test
    fun aChildWritesBackWhatItIsSent() {
        val child = assertNotNull(ChildProcess.start(if (windows) listOf("findstr", "^") else listOf("cat")))
        assertTrue(child.write("one line\nzwei Zeilen ü\n".encodeToByteArray()))
        child.closeInput()
        assertEquals(listOf("one line", "zwei Zeilen ü"), child.allOutput().lines().map { it.trimEnd('\r') }.filter { it.isNotEmpty() })
        assertEquals(0, child.waitFor())
        child.close()
    }

    // Far more than a pipe holds, both ways: were one thread to do both, each side would wait for the other.
    @OptIn(kotlin.native.concurrent.ObsoleteWorkersApi::class)
    @Test
    fun muchIsReadWhileMuchIsStillWritten() {
        val child = assertNotNull(ChildProcess.start(if (windows) listOf("findstr", "^") else listOf("cat")))
        val line = "0123456789".repeat(10) + "\n"
        val lines = 20_000
        val writer = kotlin.native.concurrent.Worker.start()
        val writing = writer.execute(kotlin.native.concurrent.TransferMode.SAFE, { child to line }) { (to, text) ->
            val some = text.repeat(100).encodeToByteArray()
            val all = (1..200).all { to.write(some) }
            to.closeInput()
            all
        }
        val read = child.allOutput().replace("\r", "")
        assertTrue(writing.result)
        assertEquals(line.length * lines, read.length)
        assertEquals(0, child.waitFor())
        child.close()
        writer.requestTermination().result
    }

    @Test
    fun itsExitCodeAndErrorsAreRead() {
        val child = assertNotNull(ChildProcess.start(shell("echo wrong 1>&2 & exit 7".let { if (windows) it else "echo wrong 1>&2; exit 7" })))
        val buffer = ByteArray(64)
        val n = child.readErrors(buffer)
        assertEquals("wrong", buffer.decodeToString(0, n).trim())
        assertEquals(7, child.waitFor())
        assertEquals(7, child.exitCode)
        child.close()
    }

    @Test
    fun itRunsInItsDirectoryWithItsEnvironment() {
        val directory = FilePath.of(if (windows) "C:\\Windows" else "/")
        val child = assertNotNull(
            ChildProcess.start(shell(if (windows) "cd & echo %DITTO_CHILD%" else "pwd; echo \"\$DITTO_CHILD\""), directory, mapOf("DITTO_CHILD" to "a b\"c")),
        )
        val lines = child.allOutput().lines().map { it.trimEnd('\r') }.filter { it.isNotEmpty() }
        val shown = if (windows) directory.text.replace('/', '\\') else directory.text
        assertEquals(listOf(shown.lowercase(), "a b\"c"), listOf(lines[0].lowercase()) + lines.drop(1))
        child.waitFor()
        child.close()
    }

    @Test
    fun endingItEndsIt() {
        val child = assertNotNull(ChildProcess.start(if (windows) listOf("ping", "-n", "60", "127.0.0.1") else listOf("sleep", "60")))
        assertNull(child.exitCode)
        child.end()
        child.waitFor()
        assertNotNull(child.exitCode)
        child.close()
    }

    @Test
    fun aProgramThatIsNotThereDoesNotStart() {
        assertNull(ChildProcess.start(listOf("ditto-no-such-program-anywhere")))
        assertNull(ChildProcess.start(listOf("ditto-no-such-program-anywhere"), FilePath.of(".")), "nor started in a directory")
    }

    @Test
    fun wordsAreQuotedAsWindowsReadsThem() {
        assertEquals("a \"b c\" \"\" \"d\\\"e\" \"f\\\\\\\"\" g\\h", windowsCommandLine(listOf("a", "b c", "", "d\"e", "f\\\"", "g\\h")))
    }
}
