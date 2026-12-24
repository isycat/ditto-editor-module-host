package toolkit.files

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The steps a file is written whole by ([writeWhole]), over files kept in memory that note each step and fail where told. */
class WholeWritesTest {
    private class Memory(private val content: String, private val failAt: String? = null) : WholeSteps<String> {
        val files = HashMap<String, String>()
        val changed = HashMap<String, Long>()
        val steps = ArrayList<String>()
        var time = 0L

        /** Run once, just before the rename: another writer coming between. */
        var between: (() -> Unit)? = null

        private fun step(name: String) {
            steps += name
            if (name == failAt) throw FileProblem("the disk failed at $name")
        }

        override fun beside(target: String, ending: String) = target + ending

        /** The files made read-only. */
        val readOnly = HashSet<String>()

        override fun refuseReadOnly(target: String) {
            if (target in readOnly) throw FileProblem("$target can't be written: $READ_ONLY")
        }

        override fun make(file: String): Boolean {
            if (file in files) return false
            files[file] = ""
            changed[file] = time
            return true
        }

        override fun modified(file: String) = changed[file]

        override fun now() = time

        override fun write(file: String, flushed: Boolean) {
            files[file] = content.take(1)
            step("write")
            files[file] = content
            if (flushed) step("flush")
        }

        override fun rename(from: String, to: String) {
            between?.also { between = null }?.invoke()
            step("rename")
            files[to] = files.remove(from) ?: throw FileProblem("There is no $from")
        }

        override fun flushDirectory(target: String) = step("flush directory")

        override fun drop(file: String) {
            files -= file
        }
    }

    @Test
    fun aReadOnlyFileStaysAsItIsWithNothingBesideIt() {
        val disk = Memory("new").apply { files["plant"] = "old"; readOnly += "plant" }
        assertFailsWith<FileProblem> { disk.writeWhole("plant", flushed = true) }
        assertEquals(mapOf("plant" to "old"), disk.files.toMap())
        assertEquals(emptyList(), disk.steps)
    }

    @Test
    fun theDiskHasTheNewFileBeforeItTakesTheOldOnesPlaceAndItsNameBeforeTheSaveEnds() {
        val disk = Memory("new").apply { files["plant"] = "old" }
        disk.writeWhole("plant", flushed = true)
        assertEquals(listOf("write", "flush", "rename", "flush directory"), disk.steps)
        assertEquals(mapOf("plant" to "new"), disk.files.toMap())
    }

    @Test
    fun aCrashCopyWaitsForNoFlush() {
        val disk = Memory("new")
        disk.writeWhole("plant", flushed = false)
        assertEquals(listOf("write", "rename"), disk.steps)
    }

    @Test
    fun aFailureBeforeTheRenameEndsLeavesTheOldFileAloneAndIsSaid() {
        for (step in listOf("write", "flush", "rename")) {
            val disk = Memory("new", failAt = step).apply { files["plant"] = "old" }
            assertFailsWith<FileProblem>(step) { disk.writeWhole("plant", flushed = true) }
            assertEquals(mapOf("plant" to "old"), disk.files.toMap(), "failing at $step")
        }
    }

    @Test
    fun aDirectoryThatDoesNotFlushIsSaidWithTheNewFileInPlace() {
        val disk = Memory("new", failAt = "flush directory").apply { files["plant"] = "old" }
        assertFailsWith<FileProblem> { disk.writeWhole("plant", flushed = true) }
        assertEquals(mapOf("plant" to "new"), disk.files.toMap())
    }

    @Test
    fun twoWritersOfOneFileNeverMix() {
        val disk = Memory("first")
        // The second starts and ends while the first is about to put its file in place.
        disk.between = {
            assertEquals("first", disk.files["plant$SAVING"])
            val own = disk.ownBeside("plant")
            assertTrue(own != "plant$SAVING" && own.endsWith(SAVING), own)
            disk.files[own] = "second"
            disk.files["plant"] = disk.files.remove(own)!!
        }
        disk.writeWhole("plant", flushed = true)
        assertEquals(mapOf("plant" to "first"), disk.files.toMap())
    }

    @Test
    fun aFileACrashLeftGoesWithALaterWrite() {
        val disk = Memory("new")
        disk.make("plant$SAVING")
        disk.time = LEFT_AFTER
        disk.writeWhole("plant", flushed = true)
        assertEquals(setOf("plant", "plant$SAVING"), disk.files.keys.toSet(), "it may still be another's")
        disk.time = LEFT_AFTER + 1
        disk.writeWhole("plant", flushed = true)
        assertEquals(setOf("plant"), disk.files.keys.toSet())
    }

    /** The system's own calls: every way of writing lands whole and leaves nothing beside it, whatever a crash left there. */
    @Test
    fun theSystemsOwnWritesLandWhole() {
        val dir = Disk.temporaryDirectory("whole-writes")
        val file = dir.resolve("plant")
        val left = dir.resolve("plant$SAVING")
        Disk.write(file, byteArrayOf(1))
        assertContentEquals(byteArrayOf(1), Disk.read(file))
        Disk.writeUnflushed(file, byteArrayOf(2, 3))
        assertContentEquals(byteArrayOf(2, 3), Disk.read(file))
        // Another writer's, just written: left alone. Then one a crash left long ago: gone.
        Disk.writeUnflushed(left, byteArrayOf(9))
        Disk.write(file, byteArrayOf(4))
        assertContentEquals(byteArrayOf(9), Disk.read(left))
        Disk.setModified(left, 1_700_000_000_000)
        Disk.copy(file, dir.resolve("copy"))
        Disk.write(file, ByteArray(0))
        assertContentEquals(ByteArray(0), Disk.read(file))
        assertEquals(listOf("copy", "plant"), Disk.entries(dir).map { it.path.name }.sorted())
        for (entry in Disk.entries(dir)) Disk.delete(entry.path)
        Disk.delete(dir)
    }

    /** A name that fits only without the ending of the file written beside it: the failure names the file asked for. */
    @Test
    fun aFailureOfTheFileBesideNamesTheFileSaved() {
        val dir = Disk.temporaryDirectory("whole-writes")
        val file = dir.resolve("p".repeat(250))
        val source = dir.resolve("source")
        try {
            Disk.write(source, byteArrayOf(1))
            for (write in listOf({ Disk.write(file, byteArrayOf(1)) }, { Disk.copy(source, file) })) {
                val message = assertFailsWith<FileProblem> { write() }.message.orEmpty()
                assertTrue("$file" in message && SAVING !in message, message)
            }
        } finally {
            Disk.delete(source)
            Disk.delete(dir)
        }
    }
}
