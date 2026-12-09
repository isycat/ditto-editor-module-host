package toolkit.text

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot

/**
 * Snapshot state of a process-wide object (an `object`'s settings), readable in every snapshot, those taken before it
 * was made too. Such an object loads where it is first used, on any thread, often while a composition runs in a
 * snapshot taken earlier; state made outside a snapshot then has only a record newer than that snapshot, and reading it
 * there throws ("Reading a state that was created after the snapshot was taken"). Made in a snapshot of its own, it also
 * has the record every snapshot reads, as state a composition makes.
 */
fun <T> processStateOf(value: T): MutableState<T> = Snapshot.withMutableSnapshot { mutableStateOf(value) }
