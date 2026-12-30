package toolkit.ui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.LocalQuestions
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.Progress
import com.isycat.compose.ditto.Tone
import kotlinx.coroutines.delay

/** What a program tells the person over its window, as the design's notice ([NoticeBar]): a job under way, what came of it, what is worth knowing. */
interface Notice {
    val text: String
    val about: String get() = ""

    /** How bad it is, which its mark says. */
    val tone: Tone get() = Tone.Quiet
    val actions: List<NoticeAction> get() = emptyList()

    /** How far along what it tells of is, while it is under way: it cannot be put away then. */
    val progress: Progress? get() = null

    /** Whether it goes by itself after a few seconds, as one that only says that something was done; one of a failure stays. */
    val goes: Boolean get() = false
}

fun Notice(text: String, about: String = "", tone: Tone = Tone.Quiet, goes: Boolean = false, actions: List<NoticeAction> = emptyList()): Notice =
    PlainNotice(text, about, tone, goes, actions)

private class PlainNotice(override val text: String, override val about: String, override val tone: Tone, override val goes: Boolean, override val actions: List<NoticeAction>) : Notice

/** [notice], until it is put away or goes by itself: [onClose] either way. While a question stands over the view it waits, and its time with it. */
@Composable
fun NoticeShown(notice: Notice, onClose: () -> Unit) {
    if (LocalQuestions.current?.stands == true) return
    val goes = notice.goes
    LaunchedEffect(notice, goes) {
        if (!goes) return@LaunchedEffect
        delay(NOTICE_STAYS_MS)
        onClose()
    }
    NoticeBar(notice.text, tone = notice.tone, about = notice.about, actions = notice.actions, progress = notice.progress, onClose = onClose.takeIf { notice.progress == null })
}

/** How far under a window's title bar its notices stand, where the program says nothing else. */
val NOTICE_TOP: Dp = 8.dp

/**
 * Where a window's notice stands: over what the window holds, [NOTICE_TOP] under its title bar, in the middle. One shows at
 * a time. A press on its buttons leaves the keyboard where it was, as the notice, and the button with it, goes.
 */
@Composable
fun BoxScope.NoticePlace(notice: @Composable () -> Unit) = NoticePlace(NOTICE_TOP, notice)

/** [NoticePlace], [top] under the title bar. */
@Composable
fun BoxScope.NoticePlace(top: Dp, notice: @Composable () -> Unit) {
    PlacedNotice(Modifier.align(Alignment.TopCenter).padding(start = 8.dp, end = 8.dp, top = top.coerceAtLeast(0.dp)).leavesKeyboard(), content = notice)
}

/** How long a notice that goes by itself stays. */
const val NOTICE_STAYS_MS = 6_000L
