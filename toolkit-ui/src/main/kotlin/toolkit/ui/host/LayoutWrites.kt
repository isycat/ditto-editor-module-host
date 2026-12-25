@file:OptIn(androidx.compose.runtime.ExperimentalComposeRuntimeApi::class)

package toolkit.ui.host

import androidx.compose.runtime.ControlledComposition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.tooling.CompositionRegistrationObserver
import androidx.compose.runtime.tooling.ObservableComposition
import androidx.compose.runtime.tooling.observe
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Tells whether laying out wrote state that a composition of [recomposer] reads, so that it is to be composed again. The
 * recomposer itself says only that work is pending, which an animation waiting for the next frame is too. On the
 * interface's thread; state may be applied on any.
 */
internal class LayoutWrites(recomposer: Recomposer) {
    private val compositions = LinkedHashSet<ControlledComposition>()

    /** What was applied while something lays out. */
    private val written = ConcurrentLinkedQueue<Set<Any>>()

    @Volatile
    private var laying = false

    init {
        recomposer.observe(object : CompositionRegistrationObserver {
            override fun onCompositionRegistered(composition: ObservableComposition) {
                compositions += composition as ControlledComposition
            }

            override fun onCompositionUnregistered(composition: ObservableComposition) {
                compositions -= composition as ControlledComposition
            }
        })
        Snapshot.registerApplyObserver { changed, _ -> if (laying) written += changed }
    }

    /**
     * Runs [layOut]; whether a composition is out of date after it: what it read was written, or the recomposer has marked it
     * already, which forgets what it read.
     */
    fun readAfter(layOut: () -> Unit): Boolean {
        // What the frame's effects wrote before is not layout's.
        Snapshot.sendApplyNotifications()
        laying = true
        try {
            layOut()
            Snapshot.sendApplyNotifications()
        } finally {
            laying = false
        }
        var read = compositions.any { it.hasInvalidations }
        while (true) {
            val changed = written.poll() ?: return read
            read = read || compositions.any { it.observesAnyOf(changed) }
        }
    }
}
