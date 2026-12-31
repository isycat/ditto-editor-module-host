package toolkit.appshell

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.AnswerRow
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.DialogFrame
import com.isycat.compose.ditto.DialogWidth
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.ProgressBar
import com.isycat.compose.ditto.Text
import kotlinx.coroutines.delay
import toolkit.appshell.update.Updates
import toolkit.text.loc
import toolkit.ui.OverWindow
import toolkit.updates.UpdateStep
import kotlin.time.Duration.Companion.seconds

/**
 * The question whether to update [program] (its name), over the window it is composed in, while [updates] asks it: Now
 * (Enter; [onNow]), For next launch, and Not today (Escape) aside. While the person waits for it, how far it is; and why
 * where it could not be made. [onNextLaunch] is what brings it in meanwhile.
 */
@Composable
fun UpdatePrompt(updates: Updates, program: String, onNow: () -> Unit, onNextLaunch: () -> Unit) {
    val new = updates.asking ?: return
    val failure = updates.failure
    val width = Modifier.width(DialogWidth.Question)
    OverWindow {
        when {
            failure != null -> DialogFrame("{program} was not updated".loc("program" to program), updates::close, width, onEnter = updates::close, outside = true, foot = { AnswerRow("Close".loc, updates::close) }) {
                Text(failure, Modifier.padding(horizontal = 24.dp), color = Ditto.colors.onSurfaceVariant)
                Text("You still have version {version}.".loc("version" to updates.version), Modifier.padding(horizontal = 24.dp), color = Ditto.colors.onSurfaceVariant)
            }
            updates.working -> DialogFrame(
                "Updating {program}".loc("program" to program), onNextLaunch, width.leavesEnter(), outside = false,
                foot = { AnswerRow("For next launch".loc, onNextLaunch) },
            ) {
                val doing = when {
                    updates.share != null -> "Downloading version {version}"
                    updates.step == UpdateStep.TRYING -> "Starting version {version} once, to see that it works"
                    else -> "Putting version {version} in place"
                }
                Text(doing.loc("version" to new.version), Modifier.padding(horizontal = 24.dp), color = Ditto.colors.onSurfaceVariant)
                if (updates.step == UpdateStep.TRYING && isLong(updates.step)) {
                    Text("This is taking longer than usual. You can go on working and have it at the next launch.".loc, Modifier.padding(horizontal = 24.dp), color = Ditto.colors.onSurfaceVariant)
                }
                ProgressBar(updates.share, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp))
            }
            else -> DialogFrame(
                "Update {program}?".loc("program" to program), updates::notToday, width, onEnter = onNow, outside = false,
                foot = {
                    AnswerRow(
                        "Now".loc, onNow, onCancel = onNextLaunch, cancel = "For next launch".loc,
                        aside = { Button("Not today".loc, updates::notToday, kind = ButtonKind.Text) },
                    )
                },
            ) {
                Text("Version {new} is ready. You have {version}.".loc("new" to new.version, "version" to updates.version), Modifier.padding(horizontal = 24.dp), color = Ditto.colors.onSurfaceVariant)
            }
        }
    }
}

/** Whether [step] has taken so long that the person wonders. */
@Composable
private fun isLong(step: UpdateStep?): Boolean = produceState(false, step) {
    value = false
    delay(LONG)
    value = true
}.value

private val LONG = 15.seconds

/**
 * Its one button has the keys as it shows, so a second Enter on "Now" would press it, and the program would not start anew.
 * Space still presses it, and Escape does the same.
 */
private fun Modifier.leavesEnter() = onPreviewKeyEvent { it.key == Key.Enter || it.key == Key.NumPadEnter }
