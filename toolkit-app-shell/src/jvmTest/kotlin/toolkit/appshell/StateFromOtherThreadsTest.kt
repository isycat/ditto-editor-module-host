package toolkit.appshell

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import toolkit.text.processStateOf
import toolkit.ui.EditorTheme
import toolkit.ui.Label

/**
 * State another thread sets in the middle of the composition that first reads it ([processStateOf]) shows as it was set,
 * though Compose says a change only of what some composition has read (EDITOR-25, EDITOR-32).
 */
@OptIn(ExperimentalTestApi::class)
class StateFromOtherThreadsTest {
    /** How the other thread sets it: Compose hears of the change at once, or as its next frame comes. */
    private enum class Sets(val set: (() -> Unit) -> Unit) {
        PLAINLY({ it() }),
        IN_A_SNAPSHOT({ Snapshot.withMutableSnapshot(it) }),
        AND_ANOTHER_SNAPSHOT_APPLIES({ it(); Snapshot.withMutableSnapshot { mutableStateOf(0) } }),
        AND_SAYS_SO({ it(); Snapshot.sendApplyNotifications() }),
    }

    /** What shows once all rests of a state set [before] it is first read, or right after, in the window's first composition or a later one. */
    private fun shown(how: Sets, before: Boolean, first: Boolean): String {
        var text = ""
        runComposeUiTest {
            val state = processStateOf("old")
            val set = { thread { how.set { state.value = "new" } }.join() }
            var shows by mutableStateOf(first)
            setContent {
                EditorTheme {
                    Column {
                        if (shows) {
                            if (before) remember { set() }
                            Label(state.value, Modifier.testTag("state"))
                            if (!before) remember { set() }
                        }
                    }
                }
            }
            waitForIdle()
            shows = true
            waitForIdle()
            text = onNodeWithTag("state").fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("")
        }
        return text
    }

    @Test
    fun whatAnotherThreadSetsAsItIsFirstReadShows() {
        val old = ArrayList<String>()
        for (how in Sets.entries) for (before in listOf(true, false)) for (first in listOf(true, false)) {
            if (shown(how, before, first) != "new") old += "$how, ${if (before) "before" else "after"} it is read, in ${if (first) "the first" else "a later"} composition"
        }
        assertEquals(emptyList(), old, "still shows what it was")
    }
}
