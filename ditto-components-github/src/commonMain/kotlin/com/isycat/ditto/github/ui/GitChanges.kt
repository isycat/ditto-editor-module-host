package com.isycat.ditto.github.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.ScrollColumn
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.TextArea
import com.isycat.compose.ditto.ValueChange
import com.isycat.ditto.github.ChangeKind
import com.isycat.ditto.github.ConflictResolution
import com.isycat.ditto.github.GitChange
import com.isycat.ditto.github.GitOp
import com.isycat.ditto.github.GitRepoSnapshot
import toolkit.text.loc
import toolkit.ui.Icons

/** What the working tree holds over the last commit, and the message that commits it. */
@Composable
internal fun ColumnScope.GitChangesTab(git: GitController, document: GitDocument, active: GitProject, snapshot: GitRepoSnapshot) {
    val (conflicts, others) = snapshot.changes.partition { it.kind == ChangeKind.CONFLICTED }
    val (staged, unstaged) = others.partition { it.staged }
    val itemOf = { change: GitChange -> git.program.itemOf(change.path, snapshot.projectSubdir, active, document) }
    if (document.dirty) {
        UnsavedEdits(
            git.busy,
            onSave = { git.saveNow(document) },
            onSaveAndCommit = { git.saveAndCommit(document) },
        )
    }
    ScrollColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
        if (snapshot.unfinished || conflicts.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f)) { GitHeading("Conflicts ({count})".loc("count" to conflicts.size)) }
                if (snapshot.merging) AbortButton(git, "Abort merge".loc, GitOp.AbortMerge)
                if (snapshot.reverting) AbortButton(git, "Abort revert".loc, GitOp.AbortRevert)
            }
            conflicts.forEach { change ->
                ChangeItems(git, document, listOf(change to itemOf(change)), GIT_CONFLICT_ROW)
                Row(Modifier.padding(start = DIFF_INSET, top = 6.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
                    KeepButton(git, change, "Keep ours".loc, ConflictResolution.OURS)
                    KeepButton(git, change, "Keep theirs".loc, ConflictResolution.THEIRS)
                }
            }
        } else if (others.isEmpty()) {
            CleanTree()
        }
        ChangeList(git, document, staged, itemOf, "Staged ({count})".loc("count" to staged.size), "Unstage all".loc) { change, _ ->
            PieceButton(git, GitIcons.Minus, "Unstage".loc) { git.performOp(GitOp.Unstage(listOf(change.path))) }
        }
        ChangeList(git, document, unstaged, itemOf, "Changes ({count})".loc("count" to unstaged.size), "Stage all".loc) { change, item ->
            PieceButton(git, Icons.Undo, "Discard".loc) {
                git.pendingDialog = GitDialogState.DiscardConfirm(item, change)
            }
            PieceButton(git, Icons.Plus, "Stage".loc) { git.performOp(GitOp.Stage(listOf(change.path))) }
        }
    }
    CommitBox(
        git,
        if (snapshot.unfinished) "Commit".loc else "Commit ({count})".loc("count" to staged.size),
        ready = conflicts.isEmpty() && (staged.isNotEmpty() || snapshot.merging),
    )
}

@Composable
private fun UnsavedEdits(busy: Boolean, onSave: () -> Unit, onSaveAndCommit: () -> Unit) = Column(
    Modifier.fillMaxWidth().background(Ditto.raised, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 8.dp).testTag(GIT_UNSAVED_BANNER),
    Arrangement.spacedBy(6.dp),
) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Icon(Icons.Save, null, size = Ditto.sizes.smallIcon, tint = Ditto.colors.warning)
        Text("Unsaved edits in open document".loc, Modifier.weight(1f), style = Ditto.type.body)
    }
    Row(Modifier.padding(start = 24.dp), Arrangement.spacedBy(6.dp)) {
        Button("Save".loc, onSave, enabled = !busy)
        Button("Save & commit".loc, onSaveAndCommit, kind = ButtonKind.Main, enabled = !busy)
    }
}

@Composable
private fun CleanTree() = Column(
    Modifier.fillMaxWidth().padding(vertical = 24.dp),
    Arrangement.spacedBy(8.dp),
    Alignment.CenterHorizontally,
) {
    Icon(GitIcons.Done, null, size = 24.dp, tint = Ditto.colors.success)
    Text("Nothing to commit".loc, style = Ditto.type.body, color = Ditto.colors.onSurfaceVariant)
}

@Composable
private fun KeepButton(git: GitController, change: GitChange, text: String, keep: ConflictResolution) =
    Button(text, { git.performOp(GitOp.ResolveConflict(change.path, keep), reloadAfter = true) }, enabled = !git.busy)

/** [changes] under [heading], which has [all] to stage or unstage every one of them; each ends with [actions]. */
@Composable
private fun ChangeList(
    git: GitController,
    document: GitDocument,
    changes: List<GitChange>,
    itemOf: (GitChange) -> GitItem,
    heading: String,
    all: String,
    actions: @Composable (GitChange, GitItem) -> Unit,
) {
    if (changes.isEmpty()) return
    GitHeading(heading, all, !git.busy) { git.stageAllChanges(stage = !changes.first().staged) }
    ChangeItems(git, document, changes.map { it to itemOf(it) }, GIT_CHANGE_ROW, actions)
}

@Composable
private fun PieceButton(git: GitController, icon: ImageVector, name: String, onClick: () -> Unit) =
    IconButton(icon, name, onClick, size = IconSize.Small, enabled = !git.busy)

/** Changed files of the working tree, each marked [tag]. A press picks what one holds in the view, or unfolds what changed in it. */
@Composable
private fun ChangeItems(
    git: GitController,
    document: GitDocument,
    changes: List<Pair<GitChange, GitItem>>,
    tag: String,
    actions: @Composable (GitChange, GitItem) -> Unit = { _, _ -> },
) {
    val byPath = changes.associateBy { (change, _) -> change.path }
    ItemList(
        changes.map { (change, item) ->
            val key = GitController.worktreeDiffKey(change.path)
            changedItem(change.path, item, change.kind, git.expandedDiffPath == change.path, Modifier.testTag("$tag:${change.path}"), {
                DiffRows(
                    git.diffsByKey[key],
                    loading = git.loadingKeys[key] == true,
                    sides = change.kind == ChangeKind.CONFLICTED,
                )
            }) { actions(change, item) }
        },
        picked = null,
        onPick = { path ->
            path?.let(byPath::get)?.let { (change, item) -> if (!git.program.select(document, item) && item.told) git.toggleChangeDiff(change) }
        },
        onOpen = { path, _ -> byPath[path]?.let { (change, _) -> git.toggleChangeDiff(change) } },
    )
}

/** A changed [item] of the project in its list: what it is, how it changed, [what] changed in it once [open] where that can be told, and what can be done with it. */
@Composable
internal fun changedItem(
    path: String,
    item: GitItem,
    change: ChangeKind,
    open: Boolean,
    modifier: Modifier = Modifier,
    what: @Composable ColumnScope.() -> Unit,
    actions: (@Composable () -> Unit)? = null,
): ListItem<String> {
    val (word, tint) = change.told()
    return ListItem(
        path,
        item.name,
        value = word,
        valueColor = tint,
        icon = item.icon,
        about = item.about,
        settings = what.takeIf { item.told },
        open = open.takeIf { item.told },
        modifier = modifier,
        trail = actions?.let { does -> { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { does() } } },
    )
}

/**
 * What changed in a file, a line for each value: as it was, struck out, and as it is. Where they are two [sides] to
 * choose between, neither is old: each stands under the value's name.
 */
@Composable
internal fun DiffRows(changes: List<GitValueChange>?, loading: Boolean, sides: Boolean = false) =
    Column(Modifier.fillMaxWidth().testTag(GIT_DIFF_BOX)) {
        when {
            loading || changes == null -> Caption("Loading diff…".loc)
            changes.isEmpty() -> Caption("Nothing to show here".loc)
            else -> changes.forEach { change ->
                if (sides) Sides(change.name, ours = change.after, theirs = change.before) else ValueChange(change.name, change.before, change.after)
            }
        }
    }

/** The value [name] on both sides; a side without it shows a dash. */
@Composable
private fun Sides(name: String, ours: String?, theirs: String?) = Column(Modifier.fillMaxWidth()) {
    Text(name, style = Ditto.type.caption, color = Ditto.colors.onSurfaceVariant)
    listOf("Ours".loc to ours, "Theirs".loc to theirs).forEach { (side, value) ->
        PropertyRow(side) { Text(value ?: "–", style = Ditto.type.body) }
    }
}

@Composable
private fun AbortButton(git: GitController, text: String, op: GitOp) =
    Button(text, { git.performOp(op, reloadAfter = true) }, enabled = !git.busy)

/** The message, and the commit under it, its button named [does] and to be pressed once what it commits is [ready]. */
@Composable
private fun CommitBox(git: GitController, does: String, ready: Boolean) =
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(8.dp), Alignment.End) {
        TextArea(
            git.commitDraft,
            { git.commitDraft = it },
            "Commit message…".loc,
            Modifier.fillMaxWidth().testTag(GIT_COMMIT_FIELD),
            placeholder = "Commit message…".loc,
            least = 2,
            onDraft = { draft -> draft?.let { git.commitDraft = it } },
        )
        Button(
            does,
            { git.commitStaged() },
            Modifier.testTag(GIT_COMMIT_BUTTON),
            kind = ButtonKind.Main,
            enabled = !git.busy && git.commitDraft.isNotBlank() && ready,
        )
    }

@Composable
private fun ChangeKind.told(): Pair<String, Color> = when (this) {
    ChangeKind.MODIFIED -> "Modified".loc to Ditto.colors.warning
    ChangeKind.ADDED -> "Added".loc to Ditto.colors.success
    ChangeKind.DELETED -> "Deleted".loc to Ditto.colors.error
    ChangeKind.RENAMED -> "Renamed".loc to Ditto.colors.warning
    ChangeKind.UNTRACKED -> "Untracked".loc to Ditto.colors.success
    ChangeKind.CONFLICTED -> "Conflict".loc to Ditto.colors.error
}

private val DIFF_INSET = 34.dp
