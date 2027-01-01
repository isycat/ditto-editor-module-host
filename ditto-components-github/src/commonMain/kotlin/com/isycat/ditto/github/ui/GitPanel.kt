package com.isycat.ditto.github.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tone
import com.isycat.ditto.github.ChangeKind
import com.isycat.ditto.github.GitChange
import com.isycat.ditto.github.GitOp
import com.isycat.ditto.github.GitRepoSnapshot
import toolkit.text.SourceText
import toolkit.text.loc
import toolkit.ui.Icons

/** Test tags of the Git panel and its dialogs. */
const val GIT_PANEL_CONTENT = "git-panel-content"
const val GIT_TABS = "git-tabs"
const val GIT_UNSAVED_BANNER = "git-unsaved-banner"
const val GIT_CONFLICT_ROW = "git-conflict-row"
const val GIT_CHANGE_ROW = "git-change-row"
const val GIT_DIFF_BOX = "git-diff-box"
const val GIT_COMMIT_FIELD = "git-commit-field"
const val GIT_COMMIT_BUTTON = "git-commit-button"
const val GIT_BRANCH_LIST = "git-branch-list"
const val GIT_COMMIT_ROW = "git-commit-row"
const val GIT_COMMIT_DETAIL = "git-commit-detail"
const val GIT_LOAD_MORE = "git-load-more"
const val GIT_DIALOG = "git-dialog"

/** What a program's panel for git is called, and the icon it has. */
val GIT_PANEL_TITLE: SourceText = "Git"
val GitPanelIcon: ImageVector get() = GitIcons.Branches

/** The sign in the panel's head that git is at work, for as long as it is. */
@Composable
fun GitPanelMark(git: GitController) {
    if (git.busy) LoadingMark(size = 16.dp)
}

/**
 * What a program's panel for git holds, for [document]: nothing where that is no project in a repository
 * ([GitController.projectOf]), which the program shows no panel for.
 */
@Composable
fun ColumnScope.GitPanelContent(git: GitController, document: GitDocument) {
    val active = git.projectOf(document) ?: return
    val snapshot = git.snapshot
    Column(
        Modifier.weight(1f, fill = false).fillMaxWidth().testTag(GIT_PANEL_CONTENT)
            .padding(start = Ditto.sizes.padding, end = Ditto.sizes.padding, bottom = Ditto.sizes.padding),
        Arrangement.spacedBy(Ditto.sizes.gap),
    ) {
        if (snapshot == null) {
            Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { Caption("Loading…".loc) }
            return@Column
        }
        snapshot.onGitHub?.let { RepositoryLine(it) }
        BranchLine(git, snapshot)
        SegmentedChoice(
            GitTab.entries.map { Choice(it, it.title()) },
            git.selectedTab,
            { git.selectedTab = it },
            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp).testTag(GIT_TABS),
            fill = true,
        )
        git.problem?.let { NoticeBar(it, tone = Tone.Failed, onClose = { git.problem = null }, inPanel = true) }
        when (git.selectedTab) {
            GitTab.CHANGES -> GitChangesTab(git, document, active, snapshot)
            GitTab.BRANCHES -> GitBranchesTab(git, snapshot)
            GitTab.HISTORY -> GitHistoryTab(git, document, active, snapshot)
        }
    }
}

internal fun GitTab.title(): String = when (this) {
    GitTab.CHANGES -> "Changes".loc
    GitTab.BRANCHES -> "Branches".loc
    GitTab.HISTORY -> "History".loc
}

/** The branch the project is on, or where it is with none checked out. */
private fun GitRepoSnapshot.branchName(): String =
    branch ?: detachedHash?.let { "Detached ({hash})".loc("hash" to it) } ?: "Unborn branch".loc

/** The repository on GitHub the project is in, which one worked on with git on this computer has no line for. */
@Composable
private fun RepositoryLine(name: String) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
    Icon(GitIcons.Cloud, null, size = Ditto.sizes.smallIcon, tint = Ditto.colors.onSurfaceVariant)
    Text(
        name,
        Modifier.weight(1f),
        style = Ditto.type.body,
        color = Ditto.colors.onSurfaceVariant,
        lines = 1,
    )
}

/** The branch, and what goes between it and its remote. */
@Composable
private fun BranchLine(git: GitController, snapshot: GitRepoSnapshot) =
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Icon(GitIcons.Branches, null, size = Ditto.sizes.smallIcon, tint = Ditto.colors.onSurfaceVariant)
        Text(
            snapshot.branchName(),
            Modifier.weight(1f),
            style = Ditto.type.body.copy(fontWeight = FontWeight.SemiBold),
            lines = 1,
        )
        val (ahead, behind) = snapshot.ahead to snapshot.behind
        if (snapshot.remoteUrl != null) {
            LineButton(git, GitIcons.Fetch, "Fetch".loc) { git.performOp(GitOp.Fetch) }
            LineButton(
                git,
                GitIcons.Down,
                if (behind > 0) "Pull ({count} behind)".loc("count" to behind) else "Pull".loc,
            ) { git.performOp(GitOp.Pull, reloadAfter = true) }
            if (behind > 0) Count("↓$behind")
            if (snapshot.onGitHub == null) {
                LineButton(
                    git,
                    Icons.Up,
                    if (ahead > 0) "Push ({count} ahead)".loc("count" to ahead) else "Push".loc,
                ) { git.performOp(GitOp.Push) }
            }
            if (ahead > 0) Count("↑$ahead")
        }
        LineButton(git, Icons.Refresh, "Refresh".loc, git::requestRefresh)
        if (snapshot.remoteUrl == null) {
            LineButton(git, GitIcons.AddLink, "Add remote…".loc) { git.pendingDialog = GitDialogState.AddRemote(null) }
        }
    }

@Composable
private fun LineButton(git: GitController, icon: ImageVector, name: String, onClick: () -> Unit) =
    IconButton(icon, name, onClick, enabled = !git.busy)

@Composable
private fun Count(text: String) = Text(text, style = Ditto.type.caption, color = Ditto.colors.onSurfaceVariant, lines = 1)

/** The name of a list in the panel, and the one thing done with all of it. */
@Composable
internal fun GitHeading(text: String, action: String = "", enabled: Boolean = true, onAction: () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().heightIn(min = Ditto.sizes.control), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = Ditto.type.label.copy(fontWeight = FontWeight.SemiBold), color = Ditto.colors.primary)
        if (action.isNotEmpty()) Button(action, onAction, kind = ButtonKind.Text, enabled = enabled)
    }

internal fun discardOp(change: GitChange): GitOp.Discard = if (change.kind == ChangeKind.UNTRACKED) {
    GitOp.Discard(paths = emptyList(), untracked = listOf(change.path))
} else {
    GitOp.Discard(paths = listOf(change.path), untracked = emptyList())
}

/** Small words beside or under what they are about. */
@Composable
internal fun Caption(text: String) = Text(text, style = Ditto.type.small, color = Ditto.colors.onSurfaceVariant)
