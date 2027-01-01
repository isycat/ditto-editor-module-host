package com.isycat.ditto.github.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.ScrollColumn
import com.isycat.compose.ditto.SearchField
import com.isycat.ditto.github.GitOp
import com.isycat.ditto.github.GitRepoSnapshot
import toolkit.text.loc
import toolkit.ui.Icons

/** The repository's branches, here and on its remote, and its tags. A press on a branch switches to it. */
@Composable
internal fun ColumnScope.GitBranchesTab(git: GitController, snapshot: GitRepoSnapshot) {
    if (!snapshot.branchesRead) {
        ReadFromGitHub(git, snapshot, "The branches are read from GitHub.".loc)
        return
    }
    var filter by remember { mutableStateOf("") }
    val (remote, local) = snapshot.branches.filter { it.name.contains(filter.trim(), ignoreCase = true) }.partition { it.isRemote }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        SearchField(filter, { filter = it }, "Filter branches…".loc, Modifier.weight(1f))
        IconButton(Icons.Plus, "New branch…".loc, {
            git.pendingDialog = GitDialogState.NewBranch(startPoint = null)
        }, enabled = !git.busy)
    }
    ScrollColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
        // On GitHub a branch is there and nowhere else.
        GitHeading(
            if (snapshot.onGitHub == null) "Local ({count})".loc("count" to local.size) else "Branches ({count})".loc("count" to local.size),
        )
        ItemList(
            local.map { branch ->
                ListItem(
                    branch.name,
                    branch.name,
                    aheadBehind(branch.ahead, branch.behind),
                    if (branch.isCurrent) Icons.Check else GitIcons.Branches,
                )
            },
            local.firstOrNull { it.isCurrent }?.name,
            { name -> if (name != null && !git.busy) git.requestSwitchBranch(name, isRemote = false) },
            Modifier.testTag(GIT_BRANCH_LIST),
            menu = { name -> if (git.busy) emptyList() else localMenu(git, name, snapshot) },
        )
        if (remote.isNotEmpty()) {
            GitHeading("Remote ({count})".loc("count" to remote.size))
            ItemList(
                remote.map { ListItem(it.name, it.name, icon = GitIcons.Cloud) },
                null,
                { name -> if (name != null && !git.busy) git.requestSwitchBranch(name, isRemote = true) },
                menu = { name -> if (git.busy) emptyList() else remoteMenu(git, name, snapshot.branch) },
            )
        }
        GitHeading("Tags ({count})".loc("count" to snapshot.tags.size), "New tag…".loc, !git.busy) {
            git.pendingDialog = GitDialogState.NewTag(target = null)
        }
        if (snapshot.tags.isEmpty()) {
            Caption("No tags yet".loc)
        } else {
            ItemList(
                snapshot.tags.map { ListItem(it.name, it.name, icon = GitIcons.Tag) },
                null,
                {},
                menu = { name -> if (git.busy) emptyList() else tagMenu(git, name) },
            )
        }
    }
}

private fun localMenu(git: GitController, branch: String, snapshot: GitRepoSnapshot): List<MenuEntry> = listOfNotNull(
    MenuItem("Switch".loc) { git.requestSwitchBranch(branch, isRemote = false) }.takeIf { branch != snapshot.branch },
    mergeItem(git, branch, snapshot.branch),
    branchHereItem(git, branch, "New branch from here".loc),
    MenuLine.takeIf { branch != snapshot.mainBranch },
    MenuItem("Rename".loc) { git.pendingDialog = GitDialogState.RenameBranch(branch) }
        .takeIf { branch != snapshot.mainBranch },
    MenuItem("Delete".loc, deletes = true) { git.pendingDialog = GitDialogState.DeleteBranch(branch) }
        .takeIf { branch != snapshot.branch && branch != snapshot.mainBranch },
)

private fun remoteMenu(git: GitController, branch: String, current: String?): List<MenuEntry> = listOfNotNull(
    MenuItem("Checkout locally".loc) { git.requestSwitchBranch(branch, isRemote = true) },
    mergeItem(git, branch, current),
    branchHereItem(git, branch, "New branch from here".loc),
)

private fun tagMenu(git: GitController, tag: String): List<MenuEntry> = listOf(
    branchHereItem(git, tag, "Branch from tag".loc),
    MenuItem("Delete".loc, deletes = true) { git.pendingDialog = GitDialogState.DeleteTag(tag) },
)

private fun mergeItem(git: GitController, branch: String, current: String?): MenuItem? = current?.takeIf { it != branch }?.let { into ->
    MenuItem("Merge into {branch}".loc("branch" to into)) { git.performOp(GitOp.MergeBranch(branch), reloadAfter = true) }
}

private fun branchHereItem(git: GitController, at: String, text: String): MenuItem =
    MenuItem(text) { git.pendingDialog = GitDialogState.NewBranch(startPoint = at) }

private fun aheadBehind(ahead: Int, behind: Int): String = when {
    behind > 0 -> "↑$ahead ↓$behind"
    ahead > 0 -> "↑$ahead"
    else -> ""
}
