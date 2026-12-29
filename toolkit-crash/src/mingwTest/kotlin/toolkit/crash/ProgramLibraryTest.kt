@file:OptIn(ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package toolkit.crash

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import toolkit.files.systemFiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** This test program as a program's library, which the single-file launcher calls: [CrashChild], as it is told. */
@CName("toolkit_program_main")
fun programLibraryMain(count: Int, arguments: CPointer<CPointerVar<ByteVar>>?): Int {
    check(count == 1 && arguments != null) { "$count arguments" }
    CrashChild().endAsTold()
    return ENDED
}

private const val ENDED = 7

/** A native program that is a library (toolkit-single-native's program.h) with crash reporting linked in, run by each of the launchers. */
class ProgramLibraryTest {
    /** The library marks nothing for export itself, so this also says that the handler's own marks leave its function exported. */
    @Test
    fun aLibraryThatMarksNoExportOfItsOwnStarts() = eachLauncher { launcher, root ->
        assertEquals(ENDED, run(launcher, "clean", root).second, launcher)
        assertEquals("logged before the crash\n", text(root.resolve(CrashChild.LOG)))
    }

    /** The launcher, started again, writes the minidump: it holds dump.c and says so by an export of its own. */
    @Test
    fun itsCrashIsReportedWithAMinidump() = eachLauncher { launcher, root ->
        val (pid, status) = run(launcher, "null-write", root)
        assertNotEquals(0, status, launcher)
        assertNotEquals(ENDED, status, launcher)
        val report = text(root.resolve("running/$pid/report.txt"))
        assertTrue("Crash report: the process crashed" in report, report)
        assertTrue("minidump.dmp beside this report" in report, report)
        val dump = runBlocking { systemFiles.read(root.resolve("running/$pid/minidump.dmp")) }
        assertEquals("MDMP", dump.decodeToString(0, 4))
    }

    private fun run(launcher: String, mode: String, root: FilePath): Pair<Long, Int> = runProgram(
        launcher, "one",
        mapOf(
            "TOOLKIT_SINGLE_PROGRAM" to assertNotNull(environment("PROGRAM_LIBRARY"), "the build names the library"),
            CrashChild.CHILD to mode, CrashChild.DIRECTORY to root.text,
        ),
    )

    private fun eachLauncher(test: (launcher: String, root: FilePath) -> Unit) {
        val launchers = assertNotNull(environment("PROGRAM_LAUNCHERS"), "the build names the launchers").split(';')
        assertEquals(2, launchers.size)
        for (launcher in launchers) {
            val root = runBlocking { systemFiles.temporaryDirectory("toolkit-crash") }
            try {
                test(launcher, root)
            } finally {
                runBlocking { deleteAll(root) }
            }
        }
    }

    private fun text(file: FilePath): String = runBlocking { systemFiles.read(file).decodeToString() }
}
