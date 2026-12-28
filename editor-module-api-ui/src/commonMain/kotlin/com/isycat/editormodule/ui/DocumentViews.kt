package com.isycat.editormodule.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.ViewSwitch
import toolkit.text.loc
import toolkit.ui.DOCUMENT_TOOLBAR_HEIGHT
import toolkit.ui.Splitter

/**
 * A way a module shows a document besides its source (docs/document-views.md): a preview, a live view, a table. Every
 * program on the host shows a document's ways with one choice, [DocumentModeContent]'s, so each is chosen alike everywhere.
 */
interface DocumentView {
    /** Its name on the choice, as "Preview" or "Table". */
    val name: String

    val icon: ImageVector

    /** What the choice's tip says it does. */
    val tip: String

    /**
     * Whether the document is edited in it (a live view, a table); one that only shows it (a preview) may stand beside
     * the source ([DocumentMode.Split]).
     */
    val edits: Boolean get() = false

    /** Itself, in the room the document gives it. */
    @Composable
    fun Content(modifier: Modifier)

    /** What it adds to the bar after the choice while it shows: its own tools. */
    @Composable
    fun RowScope.Tools() {}

    /** It shows now ([shown]) or no longer does, chosen on the bar: what it does as it comes and goes. */
    fun shown(shown: Boolean) {}
}

/** What a document shows: its source, one of its views, or its source beside its preview. */
sealed interface DocumentMode {
    data object Source : DocumentMode

    /** The source with the document's preview, its first view that does not edit, beside it. */
    data object Split : DocumentMode

    data class View(val view: DocumentView) : DocumentMode
}

/**
 * A document's ways and the one that shows ([mode]): the source, [views], and Split where one of them is a preview. The
 * source is the document's own; the views its module's. [order] is how the bar lists them: by default Source, then the
 * views that edit, then Split, then the views that only show. [sourceTip] is the Source choice's tip, where the module
 * says it its own way.
 */
class DocumentModes(
    val views: List<DocumentView>,
    initial: DocumentMode = DocumentMode.Source,
    order: List<DocumentMode>? = null,
    val sourceTip: String? = null,
) {
    /** The view that stands beside the source in Split: the first that does not edit; null where none, and no Split. */
    val preview: DocumentView? = views.firstOrNull { !it.edits }

    /** The choices on the bar, in order: each of Source, Split (where there is a preview) and the views once. */
    val order: List<DocumentMode> = order?.also { chosen ->
        val all = listOf(DocumentMode.Source) + listOfNotNull(preview?.let { DocumentMode.Split }) + views.map { DocumentMode.View(it) }
        require(chosen.size == all.size && chosen.toSet() == all.toSet()) { "order lists each of $all once" }
    } ?: (listOf(DocumentMode.Source) + views.filter { it.edits }.map { DocumentMode.View(it) } +
        listOfNotNull(preview?.let { DocumentMode.Split }) + views.filter { !it.edits }.map { DocumentMode.View(it) })

    var mode: DocumentMode by mutableStateOf(initial)
        private set

    /** The part of the width the source takes in Split, as the splitter was last dragged. */
    var splitFraction by mutableFloatStateOf(0.5f)

    /** The view that shows now, whole or beside the source; null for the source alone. */
    val shownView: DocumentView? get() = when (val now = mode) {
        DocumentMode.Source -> null
        DocumentMode.Split -> preview
        is DocumentMode.View -> now.view
    }

    /** Whether the source shows now, alone or in Split. */
    val sourceShown: Boolean get() = mode == DocumentMode.Source || mode == DocumentMode.Split

    /** Shows [next]; the view that went and the one that came are told. */
    fun choose(next: DocumentMode) {
        if (next == mode) return
        val before = shownView
        mode = next
        val after = shownView
        if (before !== after) {
            before?.shown(false)
            after?.shown(true)
        }
    }
}

/** The tools over a document: those of the view that shows, and [tools], the document's own; nothing where there are none. */
@Composable
fun DocumentModeBar(modes: DocumentModes, modifier: Modifier = Modifier, tools: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().toolbarHigh().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        modes.shownView?.let { view -> with(view) { Tools() } }
        tools()
    }
}

/** As tall as a document's toolbar where it holds anything, else no height at all. */
private fun Modifier.toolbarHigh(): Modifier = layout { measurable, constraints ->
    val height = if (measurable.maxIntrinsicHeight(constraints.maxWidth) == 0) 0 else DOCUMENT_TOOLBAR_HEIGHT.roundToPx()
    val placed = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
    layout(placed.width, height) { placed.place(0, 0) }
}

/** The choice of what a document shows, in [DocumentModes.order], floating at the top right of its pane; nothing where there is one way alone. */
@Composable
fun BoxScope.DocumentModeChoice(modes: DocumentModes) {
    if (modes.order.size < 2) return
    ViewSwitch(
        modes.order.map { way ->
            when (way) {
                DocumentMode.Source -> Choice(way, "Source".loc, tip = modes.sourceTip ?: "Edit it as it is written".loc)
                DocumentMode.Split -> Choice(way, "Split".loc, tip = "Edit it as it is written, with its preview beside".loc)
                is DocumentMode.View -> Choice(way, way.view.name, tip = way.view.tip)
            }
        },
        modes.mode, modes::choose, Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 16.dp),
    )
}

/**
 * What a document shows, as [modes] chose: [source] (the document's own), a view, or the source and its preview side by
 * side, with the [choice] among them floating at its top right. A module that places the choice itself gives an empty one.
 */
@Composable
fun DocumentModeContent(
    modes: DocumentModes,
    modifier: Modifier = Modifier,
    choice: @Composable BoxScope.() -> Unit = { DocumentModeChoice(modes) },
    source: @Composable (Modifier) -> Unit,
) {
    Box(modifier) {
        val whole = Modifier.fillMaxSize()
        when (val mode = modes.mode) {
            DocumentMode.Source -> source(whole)
            is DocumentMode.View -> mode.view.Content(whole)
            DocumentMode.Split -> BoxWithConstraints(whole) {
                val width = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                Row(whole) {
                    Box(Modifier.weight(modes.splitFraction.coerceIn(MIN_PART, 1f - MIN_PART)).fillMaxHeight()) { source(whole) }
                    Splitter(vertical = true, line = true, onReset = { modes.splitFraction = 0.5f }) { moved ->
                        modes.splitFraction = (modes.splitFraction + moved / width).coerceIn(MIN_PART, 1f - MIN_PART)
                    }
                    Box(Modifier.weight(1f - modes.splitFraction.coerceIn(MIN_PART, 1f - MIN_PART)).fillMaxHeight()) { modes.preview?.Content(whole) }
                }
            }
        }
        choice()
    }
}

// The least part of the width either side of Split keeps.
private const val MIN_PART = 0.15f
