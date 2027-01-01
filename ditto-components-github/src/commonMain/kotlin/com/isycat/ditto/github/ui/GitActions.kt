package com.isycat.ditto.github.ui

import com.isycat.ditto.github.ChangeKind
import com.isycat.ditto.github.GitActionResult
import com.isycat.ditto.github.GitBackend
import com.isycat.ditto.github.GitChange
import com.isycat.ditto.github.GitCommit
import com.isycat.ditto.github.GitCommitFile
import com.isycat.ditto.github.GitHubFailure
import com.isycat.ditto.github.GitOp
import com.isycat.ditto.github.ProjectGit
import com.isycat.ditto.github.RemoteInput
import com.isycat.ditto.github.isOnGitHub
import toolkit.text.loc

/** Runs a mutating [GitOp] off the UI thread, refreshes state, and where it is to [reloadAfter], has the program read its documents again. */
fun GitController.performOp(op: GitOp, reloadAfter: Boolean = false, onSuccess: () -> Unit = {}) {
    pendingDialog = null
    enqueue {
        val repo = currentProject() ?: return@enqueue
        busy = true
        problem = null
        try {
            // What is open and unsaved is a side of its own when GitHub's changes come in: it is saved first, never lost.
            if (op.bringsIn() && isOnGitHub(repo.repoRoot) && !saveAll(dirtyIn(repo.repoRoot))) return@enqueue
            when (val result = backend?.run(repo.repoRoot, op)) {
                is GitActionResult.Ok -> onSuccess()
                is GitActionResult.Failed, is GitActionResult.NotOnGitHub -> failed(repo, result) { performOp(op, reloadAfter, onSuccess) }
                null -> Unit
            }
            runRefresh()
            if (reloadAfter) reloadOpen(repo.repoRoot)
        } finally {
            busy = false
        }
    }
}

/** Whether this brings commits into the files that are open. */
private fun GitOp.bringsIn() = this == GitOp.Pull || this is GitOp.MergeBranch || this is GitOp.RevertCommit

/** Says why [result] was not done; where GitHub asks who is there first, it is asked, and then [again] does it. */
private fun GitController.failed(repo: GitProject, result: GitActionResult, again: () -> Unit) {
    if (result is GitActionResult.NotOnGitHub && result.why is GitHubFailure.SignedOut) {
        pendingDialog = GitDialogState.SignIn(repo.repoRoot, again)
    } else {
        problem = problemOf(result)
    }
}

/** What kept [result] from being done, as the person is told it; null where nothing did. */
private fun GitController.problemOf(result: GitActionResult): String? = when (result) {
    is GitActionResult.Ok -> null
    is GitActionResult.Failed -> "Git problem: {why}".loc("why" to result.reason)
    is GitActionResult.NotOnGitHub -> whyOnGitHub(result.why, program.name)
}

/** Saves [document] where it is. */
internal fun GitController.saveNow(document: GitDocument) = enqueue {
    saveAll(listOf(document))
    requestRefresh()
}

/** Stages or unstages all eligible changes in the active snapshot. */
fun GitController.stageAllChanges(stage: Boolean) {
    val paths = snapshot?.changes.orEmpty()
        .filter { if (stage) !it.staged && it.kind != ChangeKind.CONFLICTED else it.staged }
        .map { it.path }
        .distinct()
    if (paths.isNotEmpty()) performOp(if (stage) GitOp.Stage(paths) else GitOp.Unstage(paths))
}

/** Validates and commits staged changes with [message]. */
fun GitController.commitStaged(message: String = commitDraft) {
    val trimmed = message.trim()
    if (trimmed.isEmpty()) {
        problem = "Enter a commit message first".loc
        return
    }
    // A merge that keeps every file as it is here has nothing staged, and is still to be committed.
    if (snapshot?.changes.orEmpty().none { it.staged } && snapshot?.merging != true) {
        problem = "Stage at least one change before committing".loc
        return
    }
    performOp(GitOp.Commit(trimmed)) { commitDraft = "" }
}

/** Saves [document], stages changes if none are staged yet, and commits when a message is entered. */
fun GitController.saveAndCommit(document: GitDocument) {
    val trimmed = commitDraft.trim()
    enqueue {
        val repo = currentProject() ?: return@enqueue
        busy = true
        problem = null
        try {
            if (!saveAll(listOf(document))) return@enqueue
            runRefresh()
            if (trimmed.isEmpty()) {
                problem = "Enter a commit message first".loc
                return@enqueue
            }
            if (!stageIfEmpty(repo)) return@enqueue
            when (val committed = backend?.run(repo.repoRoot, GitOp.Commit(trimmed))) {
                is GitActionResult.Ok -> commitDraft = ""
                is GitActionResult.Failed, is GitActionResult.NotOnGitHub -> failed(repo, committed) { commitStaged(trimmed) }
                null -> Unit
            }
            runRefresh()
        } finally {
            busy = false
        }
    }
}

/** Switches to [branch] when clean, or opens [GitDialogState.DirtySwitch] when unsaved or uncommitted edits exist. */
fun GitController.requestSwitchBranch(branch: String, isRemote: Boolean = false) {
    val repo = currentProject() ?: return
    val hasDirty = dirtyIn(repo.repoRoot).isNotEmpty() || snapshot?.changes.orEmpty().isNotEmpty()
    if (hasDirty) {
        pendingDialog = GitDialogState.DirtySwitch(branch, isRemote)
    } else {
        val op = if (isRemote) GitOp.CheckoutRemoteBranch(branch) else GitOp.SwitchBranch(branch)
        performOp(op, reloadAfter = true)
    }
}

/** Resolves dirty state according to [choice], switches to [branch], and has the program read its documents again. */
fun GitController.confirmDirtySwitch(branch: String, isRemote: Boolean, choice: DirtySwitchChoice) {
    pendingDialog = null
    enqueue {
        val repo = currentProject() ?: return@enqueue
        val activeBackend = backend ?: return@enqueue
        busy = true
        problem = null
        try {
            if (!prepareForSwitch(repo, activeBackend, choice)) return@enqueue
            val switchOp = if (isRemote) GitOp.CheckoutRemoteBranch(branch) else GitOp.SwitchBranch(branch)
            when (val switched = activeBackend.run(repo.repoRoot, switchOp)) {
                is GitActionResult.Failed, is GitActionResult.NotOnGitHub -> failed(repo, switched) { requestSwitchBranch(branch, isRemote) }
                is GitActionResult.Ok -> Unit
            }
            runRefresh()
            reloadOpen(repo.repoRoot)
        } finally {
            busy = false
        }
    }
}

/** Validates [rawUrl] via [ProjectGit.parseRemote] and configures the `origin` remote. */
fun GitController.saveRemote(rawUrl: String) {
    val parsed = ProjectGit.parseRemote(rawUrl) as? RemoteInput.Valid ?: run {
        problem = "Enter a valid Git URL or HTTPS link".loc
        return
    }
    performOp(GitOp.SetRemote(parsed.url))
}

/** Toggles expansion of the inline change list for working-tree [change]. */
fun GitController.toggleChangeDiff(change: GitChange) {
    if (expandedDiffPath == change.path) {
        expandedDiffPath = null
        return
    }
    expandedDiffPath = change.path
    val key = GitController.worktreeDiffKey(change.path)
    if (key in diffsByKey || loadingKeys[key] == true) return
    val repo = currentProject() ?: return
    loadingKeys[key] = true
    enqueue {
        try {
            cacheDiff(key, changedIn(repo, change))
        } finally {
            loadingKeys.remove(key)
        }
    }
}

/** Toggles selection of commit [hash] in History and lazily loads its changed files (cached per SHA). */
fun GitController.toggleCommit(hash: String) {
    if (selectedCommitHash == hash) {
        selectedCommitHash = null
        expandedCommitFile = null
        return
    }
    selectedCommitHash = hash
    expandedCommitFile = null
    if (hash in commitFilesBySha || loadingKeys[hash] == true) return
    val repo = currentProject() ?: return
    loadingKeys[hash] = true
    enqueue {
        try {
            cacheCommitFiles(hash, backend?.commitFiles(repo.repoRoot, hash).orEmpty())
        } finally {
            loadingKeys.remove(hash)
        }
    }
}

/** Toggles inline change list for [file] inside historical [commit]. */
fun GitController.toggleCommitFileDiff(commit: GitCommit, file: GitCommitFile) {
    val pair = commit.hash to file.path
    if (expandedCommitFile == pair) {
        expandedCommitFile = null
        return
    }
    expandedCommitFile = pair
    val key = GitController.commitDiffKey(commit.hash, file.path)
    if (key in diffsByKey || loadingKeys[key] == true) return
    val repo = currentProject() ?: return
    loadingKeys[key] = true
    enqueue {
        try {
            val parent = commit.parents.firstOrNull()
            val before = if (parent != null && file.kind != ChangeKind.ADDED) {
                backend?.readFile(repo.repoRoot, file.oldPath ?: file.path, parent)
            } else {
                null
            }
            val after = if (file.kind != ChangeKind.DELETED) backend?.readFile(repo.repoRoot, file.path, commit.hash) else null
            cacheDiff(key, program.changes(file.path, before, after))
        } finally {
            loadingKeys.remove(key)
        }
    }
}

private suspend fun GitController.stageIfEmpty(repo: GitProject): Boolean {
    val current = snapshot?.changes.orEmpty()
    if (current.any { it.staged }) return true
    val toStage = current.filter { !it.staged && it.kind != ChangeKind.CONFLICTED }.map { it.path }.distinct()
    if (toStage.isEmpty()) return true
    return runStep { backend?.run(repo.repoRoot, GitOp.Stage(toStage)) ?: GitActionResult.Ok() }
}

private suspend fun GitController.prepareForSwitch(repo: GitProject, activeBackend: GitBackend, choice: DirtySwitchChoice): Boolean {
    val dirty = dirtyIn(repo.repoRoot)
    return when (choice) {
        DirtySwitchChoice.SAVE_AND_SWITCH -> saveAll(dirty)
        DirtySwitchChoice.STASH_AND_SWITCH -> saveAll(dirty) && runStep {
            activeBackend.run(repo.repoRoot, GitOp.Stash(stashMessage))
        }
        DirtySwitchChoice.DISCARD_AND_SWITCH -> runStep {
            val changes = snapshot?.changes.orEmpty()
            val tracked = changes.filter { it.kind != ChangeKind.UNTRACKED }.map { it.path }.distinct()
            val untracked = changes.filter { it.kind == ChangeKind.UNTRACKED }.map { it.path }.distinct()
            activeBackend.run(repo.repoRoot, GitOp.Discard(tracked, untracked))
        }
    }
}

/** Whether [block] was done; where it was not, why is said. */
private suspend fun GitController.runStep(block: suspend () -> GitActionResult): Boolean {
    val why = problemOf(block()) ?: return true
    problem = why
    return false
}

private suspend fun GitController.saveAll(documents: List<GitDocument>): Boolean {
    for (document in documents) {
        try {
            program.save(document)
        } catch (failed: GitSaveFailed) {
            problem = failed.message.orEmpty()
            return false
        }
    }
    return true
}

private suspend fun GitController.reloadOpen(repoRoot: String) {
    val failure = program.reload(repoRoot)
    if (failure != null) problem = "Project updated on disk, but could not be reloaded: {why}".loc("why" to failure)
}

private fun GitController.currentProject(): GitProject? = activeProject ?: projectInFront()

private fun GitController.dirtyIn(repoRoot: String): List<GitDocument> {
    val prefix = repoRoot.replace('\\', '/').trimEnd('/').lowercase() + "/"
    return program.documents.filter { document ->
        if (!document.dirty) return@filter false
        if (projectOf(document)?.repoRoot?.let { samePath(it, repoRoot) } == true) return@filter true
        document.project?.replace('\\', '/')?.lowercase()?.startsWith(prefix) == true
    }
}
