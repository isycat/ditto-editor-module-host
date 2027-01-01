package com.isycat.ditto.github.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.DialogWidth
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.Text
import com.isycat.ditto.github.GitOp
import com.isycat.ditto.github.ProjectGit
import com.isycat.ditto.github.RemoteInput
import toolkit.text.loc

/**
 * What git needs of a window, which a program has in its main one once: it does the work ([GitController.serve]), finds out
 * whether GitHub is offered, and asks over the window what the panel and GitHub's entries ask.
 */
@Composable
fun GitLayer(git: GitController) {
    LaunchedEffect(git) { git.serve() }
    git.gitHub?.let { gitHub -> LaunchedEffect(git) { git.gitHubOffered = gitHub.connection.offered() } }
    git.connecting?.let { GitHubDialog(it) }
    git.saveQuestion?.let { SaveQuestionDialog(it) }
    git.pendingDialog?.let { GitDialog(git, it) }
}

/** What the git panel asks before it goes on: a name, an address, or whether to lose or undo something. */
@Composable
private fun GitDialog(git: GitController, dialog: GitDialogState) {
    val close = { git.pendingDialog = null }
    val tagged = Modifier.testTag(GIT_DIALOG)
    when (dialog) {
        is GitDialogState.DirtySwitch -> {
            val switch = { choice: DirtySwitchChoice -> git.confirmDirtySwitch(dialog.branch, dialog.isRemote, choice) }
            AnswerDialog(
                "Unsaved or uncommitted changes".loc,
                close,
                "Save & switch".loc,
                { switch(DirtySwitchChoice.SAVE_AND_SWITCH) },
                tagged,
                width = DialogWidth.Form,
                others = {
                    Button("Discard & switch".loc, { switch(DirtySwitchChoice.DISCARD_AND_SWITCH) }, kind = ButtonKind.Danger)
                    // GitHub has no place to put changes aside.
                    if (git.snapshot?.onGitHub == null) {
                        Button("Stash & switch".loc, { switch(DirtySwitchChoice.STASH_AND_SWITCH) })
                    }
                },
            ) { Asked("Your open project has unsaved or uncommitted changes. Choose what to do before switching.".loc, "Switch to {branch}?".loc("branch" to dialog.branch)) }
        }
        is GitDialogState.NewBranch -> NewBranchDialog(git, dialog, close, tagged)
        is GitDialogState.RenameBranch -> RenameBranchDialog(git, dialog, close, tagged)
        is GitDialogState.NewTag -> NewTagDialog(git, dialog, close, tagged)
        is GitDialogState.SignIn -> GitHubSignInDialog(git, dialog, close, tagged)
        is GitDialogState.Disconnect -> GitHubDisconnectDialog(git, dialog, close, tagged)
        is GitDialogState.AddRemote -> RemoteDialog(git, dialog, close, tagged)
        is GitDialogState.DeleteBranch -> AnswerDialog(
            "Delete branch {branch}?".loc("branch" to dialog.name),
            close,
            "Delete".loc,
            { git.performOp(GitOp.DeleteBranch(dialog.name)) },
            tagged,
            kind = ButtonKind.Danger,
        ) {
            val onGitHub = git.snapshot?.onGitHub != null
            Asked(if (onGitHub) "It is deleted on GitHub, for everyone. A branch with commits that are not merged stays.".loc else "Unmerged commits on this branch will be refused unless deleted separately.".loc)
        }
        is GitDialogState.DeleteTag -> AnswerDialog(
            "Delete tag {tag}?".loc("tag" to dialog.name),
            close,
            "Delete".loc,
            { git.performOp(GitOp.DeleteTag(dialog.name)) },
            tagged,
            kind = ButtonKind.Danger,
        ) {
            val onGitHub = git.snapshot?.onGitHub != null
            Asked(if (onGitHub) "It is deleted on GitHub, for everyone. The commit it names stays.".loc else "The commit it names stays.".loc)
        }
        is GitDialogState.DiscardConfirm -> AnswerDialog(
            "Discard changes".loc,
            close,
            "Discard".loc,
            { git.performOp(discardOp(dialog.change), reloadAfter = true) },
            tagged,
            kind = ButtonKind.Danger,
        ) { Asked("Uncommitted edits to this file will be lost.".loc, "Discard changes to {item}?".loc("item" to dialog.item.name)) }
        is GitDialogState.RevertConfirm -> AnswerDialog(
            "Revert commit".loc,
            close,
            "Revert".loc,
            { git.performOp(GitOp.RevertCommit(dialog.commit.hash), reloadAfter = true) },
            tagged,
        ) { Asked("Creates a new commit undoing the changes from this commit.".loc, "Revert {hash} ({subject})?".loc("hash" to dialog.commit.shortHash, "subject" to dialog.commit.subject)) }
    }
}

@Composable
private fun NewBranchDialog(git: GitController, dialog: GitDialogState.NewBranch, close: () -> Unit, modifier: Modifier) {
    var name by remember(dialog) { mutableStateOf("") }
    val valid = GitController.isValidRefName(name.trim())
    AnswerDialog(
        "New branch".loc,
        close,
        "Create".loc,
        { git.performOp(GitOp.CreateBranch(name.trim(), dialog.startPoint, checkout = true), reloadAfter = true) },
        modifier,
        enabled = valid,
    ) {
        AskedName(
            "Branch name".loc,
            name,
            { name = it },
            "feature/new-layout",
            "Enter a valid branch name without spaces".loc.takeIf { name.isNotEmpty() && !valid },
        )
        val start = dialog.startPoint ?: git.snapshot?.let { it.branch ?: it.detachedHash }
        if (start != null) {
            PropertyRow("Based on".loc) {
                Icon(GitIcons.Branches, null, size = 14.dp, tint = Ditto.colors.onSurfaceVariant)
                Text(start, style = Ditto.type.body, lines = 1)
            }
        }
    }
}

@Composable
private fun RenameBranchDialog(git: GitController, dialog: GitDialogState.RenameBranch, close: () -> Unit, modifier: Modifier) {
    var name by remember(dialog) { mutableStateOf(dialog.oldName) }
    val valid = GitController.isValidRefName(name.trim())
    AnswerDialog(
        "Rename branch".loc,
        close,
        "Rename".loc,
        { git.performOp(GitOp.RenameBranch(dialog.oldName, name.trim())) },
        modifier,
        enabled = valid && name.trim() != dialog.oldName,
    ) {
        AskedName(
            "Branch name".loc,
            name,
            { name = it },
            "feature/new-layout",
            "Enter a valid branch name without spaces".loc.takeIf { name.isNotEmpty() && !valid },
        )
    }
}

@Composable
private fun NewTagDialog(git: GitController, dialog: GitDialogState.NewTag, close: () -> Unit, modifier: Modifier) {
    var name by remember(dialog) { mutableStateOf("") }
    val valid = GitController.isValidRefName(name.trim())
    AnswerDialog(
        "New tag".loc,
        close,
        "Create".loc,
        { git.performOp(GitOp.CreateTag(name.trim(), dialog.target)) },
        modifier,
        enabled = valid,
    ) {
        dialog.target?.let { Asked("Tag {target}".loc("target" to it.take(TAG_HASH_LEN))) }
        AskedName(
            "Tag name".loc,
            name,
            { name = it },
            "v1.0",
            "Enter a valid tag name without spaces".loc.takeIf { name.isNotEmpty() && !valid },
        )
    }
}

@Composable
private fun RemoteDialog(git: GitController, dialog: GitDialogState.AddRemote, close: () -> Unit, modifier: Modifier) {
    var url by remember(dialog) { mutableStateOf(dialog.currentUrl.orEmpty()) }
    val parsed = ProjectGit.parseRemote(url)
    AnswerDialog(
        "Remote".loc,
        close,
        "Save remote".loc,
        { git.saveRemote(url) },
        modifier,
        enabled = parsed is RemoteInput.Valid,
    ) {
        AskedName(
            "Remote URL".loc,
            url,
            { url = it },
            "https://github.com/user/project or git@host:user/project.git".loc,
            "Enter a valid Git URL or HTTPS link".loc.takeIf { parsed == RemoteInput.Invalid },
        )
    }
}

private const val TAG_HASH_LEN = 7
