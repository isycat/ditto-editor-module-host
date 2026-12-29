package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced

/**
 * What a window's notice may not cover: each place in the window's content marked [clearOfNotice]. The window's frame
 * makes one, gives it to its content as [LocalNoticeClearance], and moves the content below a notice that [meets] one.
 */
@Stable
class NoticeClearance {
    private var content: LayoutCoordinates? = null
    private val places = mutableStateMapOf<Any, Rect>()

    /** What the places are measured in: the content the frame moves, which moved has them where they were in it. */
    val measured: Modifier = Modifier.onPlaced { content = it }

    /** Whether [notice], given as over the content where it stands with no notice, covers any of a marked place. */
    fun meets(notice: Rect): Boolean = places.values.any { it.overlaps(notice) }

    internal fun placed(key: Any, at: LayoutCoordinates) {
        val content = content?.takeIf { it.isAttached } ?: return
        // A popup's is a window of its own, over the notice.
        if (at.findRootCoordinates() !== content.findRootCoordinates()) leave(key) else places[key] = content.localBoundingBoxOf(at)
    }

    internal fun leave(key: Any) {
        places.remove(key)
    }
}

/** The [NoticeClearance] of the window this is in; null where nothing makes room, as in what is kept out of sight. */
val LocalNoticeClearance = compositionLocalOf<NoticeClearance?> { null }

/**
 * Marks what the person works in at the top of a document, such as its find panel: a notice that stays never covers it.
 * Where it would, the window's content stands below the notice for as long as both show.
 */
@Composable
fun Modifier.clearOfNotice(): Modifier {
    val clearance = LocalNoticeClearance.current ?: return this
    val key = remember { Any() }
    DisposableEffect(clearance) { onDispose { clearance.leave(key) } }
    return onGloballyPositioned { clearance.placed(key, it) }
}
