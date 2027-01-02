package toolkit.text

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** State a process-wide object makes as it first loads, on whichever thread ([processStateOf]): read and set in compositions begun before. */
class ProcessStateTest {
    @Test
    fun stateMadeOutsideASnapshotIsUnreadableInOneTakenBeforeButProcessStateIsNot() {
        val earlier = Snapshot.takeMutableSnapshot()
        try {
            val plain = mutableStateOf(1)
            earlier.enter { assertFailsWith<IllegalStateException> { plain.value } }
            val own = processStateOf(2)
            assertEquals(2, earlier.enter { own.value })
        } finally {
            earlier.dispose()
        }
    }

    /** As a composition that chooses the language does, where another thread loaded the languages since it began (EDITOR-25). */
    @Test
    fun whatASnapshotTakenBeforeItWasMadeSetsStays() {
        val earlier = Snapshot.takeMutableSnapshot()
        val own = processStateOf("English")
        try {
            earlier.enter {
                own.value = "German"
                assertEquals("German", own.value)
            }
            earlier.apply().check()
        } finally {
            earlier.dispose()
        }
        assertEquals("German", own.value)
    }

    @Test
    fun aSnapshotTakenBeforeReadsWhatWasSetSince() {
        val own = processStateOf(1)
        val earlier = Snapshot.takeMutableSnapshot()
        try {
            own.value = 2
            earlier.enter {
                assertEquals(2, own.value)
                own.value = 3
            }
            assertEquals(3, own.value, "set for all at once")
            earlier.apply().check()
        } finally {
            earlier.dispose()
        }
        assertEquals(3, own.value)
    }

    /** As a job's worker does while the job's row is first composed (EDITOR-32). */
    @Test
    fun whatIsSetAndSaidBeforeAnEarlierSnapshotFirstReadsItIsWhatThatReads() {
        val own = processStateOf(1)
        val earlier = Snapshot.takeMutableSnapshot()
        try {
            Snapshot.withMutableSnapshot { own.value = 2 }
            Snapshot.sendApplyNotifications()
            assertEquals(2, earlier.enter { own.value })
        } finally {
            earlier.dispose()
        }
    }

    @Test
    fun whatReadItHearsOfAChangeAlone() {
        val own = processStateOf(1)
        val read = HashSet<Any>()
        Snapshot.observe(readObserver = { read += it }) { own.value }
        assertEquals(1, read.size)
        var heard = 0
        val observer = Snapshot.registerApplyObserver { changed, _ -> if (changed.any { it in read }) heard++ }
        try {
            Snapshot.sendApplyNotifications()
            heard = 0
            own.value = 1
            Snapshot.sendApplyNotifications()
            assertEquals(0, heard, "the same value is no change")
            own.value = 2
            Snapshot.sendApplyNotifications()
            assertTrue(heard > 0)
        } finally {
            observer.dispose()
        }
    }

    /** What watches state reads it in a snapshot that only reads, and may be the first to use the object. */
    @Test
    fun madeWhereStateIsOnlyRead() {
        val reading = Snapshot.takeSnapshot()
        val state = reading.enter { processStateOf(1).also { assertEquals(1, it.value) } }
        reading.dispose()
        state.value = 2
        assertEquals(2, state.value)
    }
}
