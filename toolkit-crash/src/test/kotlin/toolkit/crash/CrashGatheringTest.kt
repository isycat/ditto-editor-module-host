package toolkit.crash

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CrashGatheringTest {
    private val root: Path = createTempDirectory("crash-gathering")

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    /** A run's directory as a process leaves it: its session, its breadcrumbs, and whether it ended cleanly. */
    private fun run(pid: Long, clean: Boolean, breadcrumb: String? = null): Path {
        val directory = Files.createDirectories(root.resolve(CrashGathering.RUNNING).resolve(pid.toString()))
        Files.writeString(directory.resolve(CrashGathering.SESSION), "app=editor\npid=$pid\nstarted=2026-11-10T05:52:00Z\nexe=java\ndirectory=$root\nerrorFile=\n")
        Files.createFile(directory.resolve(CrashGathering.LOCK))
        val context = CrashContext.inMemory()
        breadcrumb?.let { context.value("gpu").set(it) }
        context.endedCleanly = clean
        val memory = context.memory
        Files.write(directory.resolve(CrashGathering.CONTEXT), ByteArray(memory.capacity()) { memory.get(it) })
        return directory
    }

    @Test
    fun aCleanEndLeavesNothing() {
        run(101, clean = true)
        assertEquals(emptyList(), CrashGathering.gather(root))
        assertFalse(Files.exists(root.resolve(CrashGathering.RUNNING).resolve("101")))
    }

    @Test
    fun aRunStillGoingIsLeftAlone() {
        val directory = run(102, clean = false)
        FileChannel.open(directory.resolve(CrashGathering.LOCK), StandardOpenOption.WRITE).use { channel ->
            channel.lock().use {
                assertEquals(emptyList(), CrashGathering.gather(root))
                assertTrue(Files.exists(directory))
            }
        }
    }

    @Test
    fun aRunWhoseProcessIsStillGoingIsLeftAloneThoughItsLockIsFree() {
        // As this process's own run would look with its lock let go: never taken for a run that ended.
        val me = ProcessHandle.current()
        val started = me.info().startInstant().get()
        val directory = Files.createDirectories(root.resolve(CrashGathering.RUNNING).resolve(me.pid().toString()))
        Files.writeString(directory.resolve(CrashGathering.SESSION), "app=editor\npid=${me.pid()}\nstarted=$started\nexe=java\n")
        Files.createFile(directory.resolve(CrashGathering.LOCK))
        assertEquals(emptyList(), CrashGathering.gather(root))
        assertTrue(Files.exists(directory), "its directory is left as it is")
        // The same id, started at another time: a process that took the id of one that ended.
        Files.writeString(directory.resolve(CrashGathering.SESSION), "app=editor\npid=${me.pid()}\nstarted=${started.minusSeconds(3600)}\nexe=java\n")
        assertEquals(1, CrashGathering.gather(root).size)
    }

    @Test
    fun anEndWithNoReportBecomesOneWithItsBreadcrumbs() {
        run(103, clean = false, breadcrumb = "NVIDIA GeForce RTX 4080")
        val report = CrashGathering.gather(root).single()
        val text = Files.readString(report.file)
        assertTrue("the process ended without saying why" in text, text)
        assertTrue("NVIDIA GeForce RTX 4080" in text, "with what the program was doing")
        assertEquals("editor", report.app)
        assertFalse(report.seen)
        assertFalse(Files.exists(report.dir.resolve(CrashGathering.CONTEXT)), "the breadcrumbs' raw file goes")
    }

    @Test
    fun theJvmsReportIsGatheredBeside() {
        run(104, clean = false)
        Files.writeString(
            root.resolve("hs_err_pid104.log"),
            """
            #
            # A fatal error has been detected by the Java Runtime Environment:
            #
            #  EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=0x0000000000000000, pid=104, tid=7
            #
            # Problematic frame:
            # C  0x0000000000000000
            #

            Native frames: (J=compiled Java code, j=interpreted, Vv=VM code, C=native code)
            C  0x0000000000000000
            C  [nvoglv64.dll+0x123456]

            """.trimIndent(),
        )
        val report = CrashGathering.gather(root).single()
        assertTrue(Files.exists(report.dir.resolve(CrashReport.HS_ERR)))
        assertFalse(Files.exists(root.resolve("hs_err_pid104.log")), "moved, not copied")
        assertEquals("EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=0x0000000000000000, pid=104, tid=7, in C  0x0000000000000000", report.summary)
        assertTrue("nvoglv64.dll+0x123456" in Files.readString(report.file), "with the crashing thread's frames")
    }

    @Test
    fun aNativeReportIsKeptAsItIs() {
        val directory = run(105, clean = true)
        Files.writeString(directory.resolve(CrashReport.REPORT), "Crash report: the process crashed\n\napp: tests\n\nWhat happened: access violation (0xC0000005) at 0x0000000000000000, address 0\n")
        val report = CrashGathering.gather(root).single()
        assertEquals("access violation (0xC0000005) at 0x0000000000000000, address 0", report.summary)
        assertEquals("tests", report.app)
    }

    @Test
    fun reportsListNewestFirstAndAreSeenOnce() {
        run(106, clean = false)
        CrashGathering.gather(root)
        run(107, clean = false)
        CrashGathering.gather(root)
        val reports = CrashReport.list(root)
        assertEquals(2, reports.size)
        reports.first().markSeen()
        assertEquals(1, CrashReport.list(root).count { !it.seen })
    }

    @Test
    fun aRunWithNoBreadcrumbsIsStillReported() {
        val directory = run(108, clean = false)
        Files.delete(directory.resolve(CrashGathering.CONTEXT))
        assertEquals(1, CrashGathering.gather(root).size)
    }
}
