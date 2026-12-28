package com.isycat.editormodule.frame

import toolkit.ui.middleButtonAutoScroll
import toolkit.text.loc
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.ListScrollbar
import toolkit.ui.Theme
import toolkit.ui.Tip
import toolkit.ui.rememberHover
import toolkit.ui.model.DocumentHistory
import com.isycat.compose.ditto.Ditto
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp

/**
 * A document's undo history since [title] opened: every named step in [undo], the current one marked and the undone
 * ones below it, faded and slanted, until a new edit replaces them. Clicking a step has [jumpTo] undo or redo everything
 * up to it; the step the document was last saved at says so. The stack's one listener is its holder's, so it is drawn
 * whenever its holder is: never skipped.
 */
@Composable
@NonSkippableComposable
fun HistoryPanel(undo: DocumentHistory, title: String, jumpTo: (Int) -> Unit, modifier: Modifier = Modifier) {
    val done = undo.history
    val undone = undo.future
    val list = rememberLazyListState()
    val last = done.size + undone.size
    fun shape(at: Int) = piece(at == 0, at == last, chosen = at == done.size)
    // The current step stays in sight as edits come.
    LaunchedEffect(done.size) { list.scrollToItem(done.size) }
    Box(modifier.fillMaxSize().background(Theme.colors.panel)) {
        LazyColumn(Modifier.fillMaxSize().middleButtonAutoScroll(list), state = list, verticalArrangement = Arrangement.spacedBy(PIECES_APART)) {
            item {
                HistoryRow("Opened {file}".loc("file" to title), shape(0), current = done.isEmpty(), saved = undo.savedAt == 0, undone = false) { jumpTo(0) }
            }
            itemsIndexed(done) { i, edit ->
                HistoryRow(edit.name, shape(i + 1), current = i == done.lastIndex, saved = undo.savedAt == i + 1, undone = false) { jumpTo(i + 1) }
            }
            itemsIndexed(undone) { i, edit ->
                HistoryRow(edit.name, shape(done.size + i + 1), current = false, saved = undo.savedAt == done.size + i + 1, undone = true) { jumpTo(done.size + i + 1) }
            }
        }
        ListScrollbar(list)
    }
}

@Composable
private fun HistoryRow(name: String, shape: Shape, current: Boolean, saved: Boolean, undone: Boolean, onClick: () -> Unit) {
    val colors = Ditto.colors
    val ink = if (current) colors.onSecondaryContainer else colors.onSurface
    val hover = rememberHover()
    Row(
        Modifier.fillMaxWidth().height(Ditto.sizes.item).background(if (current) colors.secondaryContainer else Ditto.raised, shape).clip(shape)
            .background(if (hover.hovered) colors.stateHover else Color.Transparent)
            .hoverable(hover.source).clickable(hover.source, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tip(if (undone) "Undone: click to redo up to here".loc else null, Modifier.weight(1f)) {
            Label(
                name, style = if (undone) Theme.type.body.copy(fontStyle = FontStyle.Italic) else Theme.type.body,
                color = if (undone) colors.onSurfaceVariant else ink, maxLines = 1,
            )
        }
        if (saved) {
            Spacer(Modifier.width(8.dp))
            Tip("The document's file is as it was at this step".loc) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Save, size = 12.dp, tint = if (current) ink else colors.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Label("Saved".loc, style = Theme.type.small, color = if (current) ink else colors.onSurfaceVariant)
                }
            }
        }
    }
}
