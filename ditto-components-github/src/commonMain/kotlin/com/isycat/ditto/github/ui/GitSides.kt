package com.isycat.ditto.github.ui

import com.isycat.ditto.github.ChangeKind
import com.isycat.ditto.github.GitChange
import com.isycat.ditto.github.THEIRS_MERGED
import com.isycat.ditto.github.THEIRS_REVERTED
import com.isycat.ditto.github.isOnGitHub

/** What [change] changes from the last commit; of a file with a side to choose, from the other side to this one. */
internal suspend fun GitController.changedIn(repo: GitProject, change: GitChange): List<GitValueChange> {
    suspend fun read(path: String, revision: String?) = backend?.readFile(repo.repoRoot, path, revision)
    val onGitHub = isOnGitHub(repo.repoRoot)
    val reverting = snapshot?.reverting == true
    if (change.kind == ChangeKind.CONFLICTED && (onGitHub || snapshot?.unfinished == true)) {
        val theirs = read(change.path, if (reverting) THEIRS_REVERTED else THEIRS_MERGED)
        // Git on this computer writes both sides into the file, so this side is read from its commit.
        return program.changes(change.path, theirs, read(change.path, if (onGitHub) null else "HEAD"))
    }
    val before = if (change.kind == ChangeKind.UNTRACKED) null else read(change.oldPath ?: change.path, "HEAD")
    return program.changes(change.path, before, if (change.kind == ChangeKind.DELETED) null else read(change.path, null))
}
