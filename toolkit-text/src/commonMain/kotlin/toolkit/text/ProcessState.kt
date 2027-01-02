package toolkit.text

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.concurrent.Volatile

/**
 * State of a process-wide object (an `object`'s settings), or any that other threads than the interface's set (a job's
 * progress): one value for the whole process, on every thread and in every snapshot. What is set is what everything
 * reads from then on, and what read it in composition is composed again.
 *
 * Snapshot state alone does not hold here. Such an object loads where it is first used, on any thread, often while a
 * composition runs in a snapshot taken earlier. That composition can not read state made outside a snapshot since then
 * ("Reading a state that was created after the snapshot was taken"), and what it sets on state made in one is dropped as
 * the composition ends, without a word (EDITOR-25). And what another thread sets while a composition runs that has yet to
 * read the state for the first time is lost on it: it reads the value before, and is not told of the change, which was
 * said before anything read it (EDITOR-32). So the value is kept outside snapshots, and only its changes are told
 * through one, always the process's own.
 */
fun <T> processStateOf(value: T): MutableState<T> = ProcessState(value)

private class ProcessState<T>(initial: T) : MutableState<T> {
    @Volatile
    private var kept = initial

    /** Set anew with each change, which is all it says. Made in a snapshot of its own, it has the record every snapshot reads; begun outside any, as one in a snapshot that only reads (a `snapshotFlow`) can not be. */
    private val changes: MutableState<Unit> = Snapshot.global { Snapshot.withMutableSnapshot { mutableStateOf(Unit, neverEqualPolicy()) } }

    override var value: T
        get() {
            // First, so a change between the two has what reads this composed again.
            changes.value
            return kept
        }
        set(value) {
            if (kept == value) return
            // First, so whoever hears of the change reads the value it is about.
            kept = value
            Snapshot.global { changes.value = Unit }
        }

    override fun component1(): T = value
    override fun component2(): (T) -> Unit = { value = it }
    override fun toString() = "ProcessState($kept)"
}
