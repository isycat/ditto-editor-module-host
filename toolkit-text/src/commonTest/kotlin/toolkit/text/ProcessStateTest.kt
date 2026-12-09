package toolkit.text

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** State a process-wide object makes as it first loads, on whichever thread ([processStateOf]): readable in compositions begun before. */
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
}
