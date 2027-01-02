package com.isycat.ditto.github.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Badge
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.DarkColors
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.ScrollColumn
import com.isycat.compose.ditto.Text
import com.isycat.ditto.github.GitCommit
import com.isycat.ditto.github.GitRef
import com.isycat.ditto.github.GitRefKind
import com.isycat.ditto.github.GitRepoSnapshot
import kotlin.time.Clock
import toolkit.text.loc
import toolkit.ui.Icons

/** The branch's commits, newest first, beside the lines that join them, and the picked one under them. */
@Composable
internal fun ColumnScope.GitHistoryTab(git: GitController, document: GitDocument, active: GitProject, snapshot: GitRepoSnapshot) {
    val rows = remember(snapshot.commits) { computeGraphLanes(snapshot.commits) }
    if (!snapshot.historyRead) {
        ReadFromGitHub(git, snapshot, "The history is read from GitHub.".loc)
        return
    }
    if (rows.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(18.dp), Alignment.Center) { Caption("No commits yet".loc) }
        return
    }
    val now = remember(snapshot) { Clock.System.now() }
    val lanes = rows.maxOf { it.laneCount }.coerceAtLeast(LEAST_LANES)
    val step = minOf(LANE_STEP, LANES_ROOM / lanes)
    val measurer = rememberTextMeasurer()
    val room = LocalDensity.current
    val caption = Ditto.type.caption
    BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth()) {
        val wide = maxWidth >= HASH_FROM
        val words = maxWidth - LANE_INSET - step * lanes - PIECE_INSETS - if (wide) HASH_ROOM else 0.dp
        ScrollColumn(Modifier.fillMaxWidth()) {
            ItemList(
                rows.mapIndexed { at, row ->
                    val by = "${row.commit.author} · ${CommitAge.of(row.commit.dateIso, now).told()}"
                    val names = row.commit.namesShown()
                    val taken = names.sumOf { measurer.widthOf(it.name, caption) } + with(room) { NAME_INSETS.roundToPx() } * names.size
                    commitItem(row.commit, measurer.cut(by, caption, with(room) { words.roundToPx() } - taken), names, hash = wide) {
                        val last = at == rows.lastIndex
                        CommitLanes(
                            row,
                            step,
                            ends = last && !snapshot.hasMoreCommits,
                            last,
                            Modifier.width(LANE_INSET + step * lanes).fillMaxHeight(),
                        )
                    }
                },
                picked = git.selectedCommitHash,
                onPick = { hash -> (hash ?: git.selectedCommitHash)?.let(git::toggleCommit) },
            )
            if (snapshot.hasMoreCommits) {
                Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), Alignment.Center) {
                    Button(
                        "Load more".loc,
                        {
                            git.commitPage += GitController.COMMIT_PAGE
                            git.requestRefresh()
                        },
                        Modifier.testTag(GIT_LOAD_MORE),
                        kind = ButtonKind.Text,
                        enabled = !git.busy,
                    )
                }
            }
        }
    }
    snapshot.commits.firstOrNull { it.hash == git.selectedCommitHash }?.let { commit ->
        ScrollColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
            CommitDetail(git, document, commit, CommitAge.of(commit.dateIso, now).toldWithTime()) { path ->
                git.program.itemOf(path, snapshot.projectSubdir, active, document)
            }
        }
    }
}

/** In place of what is read from GitHub, while there is no access to read it: what it is ([detail]), and the way there. */
@Composable
internal fun ReadFromGitHub(git: GitController, snapshot: GitRepoSnapshot, detail: String) =
    Column(Modifier.fillMaxWidth().padding(18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Caption(detail)
        Button("Continue on GitHub".loc, { git.pendingDialog = GitDialogState.SignIn(snapshot.repoRoot, git::requestRefresh) })
    }

/** The branches and tags at a commit that the history shows; HEAD only where it is all there is. */
private fun GitCommit.namesShown() = refs.filter { it.kind != GitRefKind.HEAD }.ifEmpty { refs }.take(REFS_SHOWN)

/** The width of [text] in [style], in pixels. */
private fun TextMeasurer.widthOf(text: String, style: TextStyle) = measure(text, style, maxLines = 1).size.width

/** [text] in [style] on one line of [room] pixels, its end cut with … where it is longer. */
private fun TextMeasurer.cut(text: String, style: TextStyle, room: Int): String {
    if (widthOf(text, style) <= room) return text
    val fits = (text.length - 1 downTo 1).firstOrNull { widthOf(text.take(it).trimEnd() + "…", style) <= room } ?: 0
    return text.take(fits).trimEnd() + "…"
}

/** [commit] in the history: its subject, who made it and when ([by]), its [hash] where there is room and the [names] at it, beside its [lines]. */
private fun commitItem(commit: GitCommit, by: String, names: List<GitRef>, hash: Boolean, lines: @Composable () -> Unit) = ListItem(
    commit.hash,
    commit.subject,
    value = if (hash) commit.shortHash else "",
    about = by,
    modifier = Modifier.testTag("$GIT_COMMIT_ROW:${commit.shortHash}"),
    trail = names.takeIf { it.isNotEmpty() }?.let { { Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { names.forEach { Badge(it.name) } } } },
    beside = lines,
)

/** The lines that pass one commit, and its dot on the middle of its piece, which the [last] of the list has no gap under. */
@Composable
private fun CommitLanes(row: GraphRow, apart: Dp, ends: Boolean, last: Boolean, modifier: Modifier) {
    val ground = Ditto.colors.surface
    val palette = GRAPH_PALETTE
    Canvas(modifier) {
        val step = apart.toPx()
        val middle = (size.height - if (last) 0f else PIECE_GAP.toPx()) / 2f
        val stroke = Stroke(LANE_WIDTH.toPx(), cap = StrokeCap.Round)
        fun at(lane: Int): Float = step * (lane + 1)
        fun edge(edge: GraphEdge, from: Float, to: Float) {
            val (start, end) = at(edge.fromLane) to at(edge.toLane)
            val bend = (from + to) / 2f
            val path = Path().apply {
                moveTo(start, from)
                cubicTo(start, bend, end, bend, end, to)
            }
            drawPath(path, palette[edge.colorIndex % palette.size], style = stroke)
        }
        row.incomingEdges.forEach { edge(it, 0f, middle) }
        if (!ends) row.outgoingEdges.forEach { edge(it, middle, size.height) }
        val dot = Offset(at(row.lane), middle)
        drawCircle(ground, DOT_ROOM.toPx(), dot)
        drawCircle(palette[row.colorIndex % palette.size], DOT.toPx(), dot)
    }
}

/** The picked commit: what can be done from it, and what it changed. Its clipboard is the one that takes text in code for every platform. */
@Suppress("DEPRECATION")
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommitDetail(git: GitController, document: GitDocument, commit: GitCommit, age: String, itemOf: (String) -> GitItem) {
    val clipboard = LocalClipboardManager.current
    val ask = { dialog: GitDialogState -> git.pendingDialog = dialog }
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp).background(Ditto.raised, RoundedCornerShape(10.dp)).padding(10.dp).testTag(GIT_COMMIT_DETAIL),
        Arrangement.spacedBy(4.dp),
    ) {
        Text(commit.subject, style = Ditto.type.body.copy(fontWeight = FontWeight.SemiBold))
        Text(
            "${commit.author} · $age · ${commit.shortHash}",
            style = Ditto.type.caption,
            color = Ditto.colors.onSurfaceVariant,
        )
        FlowRow(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
            Button("Branch here".loc, { ask(GitDialogState.NewBranch(startPoint = commit.hash)) }, enabled = !git.busy)
            Button("Tag…".loc, { ask(GitDialogState.NewTag(target = commit.hash)) }, enabled = !git.busy)
            Button("Revert".loc, { ask(GitDialogState.RevertConfirm(commit)) }, enabled = !git.busy)
            Button(
                "Copy hash".loc,
                {
                    clipboard.setText(AnnotatedString(commit.hash))
                    git.program.tell("Copied {hash}".loc("hash" to commit.shortHash))
                },
                icon = Icons.Copy,
            )
        }
        val files = git.commitFilesBySha[commit.hash]
        if (files == null || git.loadingKeys[commit.hash] == true) {
            Caption("Loading…".loc)
            return@Column
        }
        GitHeading("Changed items ({count})".loc("count" to files.size))
        val byPath = files.associateBy { it.path }
        val fold = { path: String -> byPath[path]?.let { git.toggleCommitFileDiff(commit, it) } }
        ItemList(
            files.map { file ->
                val key = GitController.commitDiffKey(commit.hash, file.path)
                changedItem(file.path, itemOf(file.path), file.kind, git.expandedCommitFile == commit.hash to file.path, what = {
                    DiffRows(git.diffsByKey[key], loading = git.loadingKeys[key] == true)
                })
            },
            picked = null,
            onPick = { path ->
                path?.let {
                    val item = itemOf(it)
                    git.program.select(document, item)
                    if (item.told) fold(it)
                }
            },
            onOpen = { path, _ -> fold(path) },
        )
    }
}

/** The lines are as wide in a history of one branch as in one of two. */
private const val LEAST_LANES = 2
private const val REFS_SHOWN = 2

/** The width the history needs to show a commit's hash in its list; its details show it always. */
private val HASH_FROM = 380.dp
private val HASH_ROOM = 70.dp

/** What the edges and gaps of a commit's piece take beside its words, and those of a name at it. */
private val PIECE_INSETS = 34.dp
private val NAME_INSETS = 21.dp
private val LANE_STEP = 14.dp

/** The width all lines share: more of them stand closer together. */
private val LANES_ROOM = 70.dp
private val LANE_INSET = 10.dp
private val LANE_WIDTH = 2.dp
private val PIECE_GAP = 2.dp
private val DOT = 4.dp
private val DOT_ROOM = 6.dp
private val GRAPH_PALETTE = listOf(DarkColors.primary, DarkColors.warning, DarkColors.success, Color(0xFF7FD1E8), Color(0xFFE89AC7))
