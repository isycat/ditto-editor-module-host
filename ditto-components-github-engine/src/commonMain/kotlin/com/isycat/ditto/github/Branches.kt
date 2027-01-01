package com.isycat.ditto.github

/**
 * Has the copy stand on [branch], its edits brought along. Where one is of a file that differs there, or a merge is not
 * finished, nothing changes and [GitHubFailure.NotCommitted] says so.
 */
suspend fun Repository.switchTo(branch: String) = change { switched(it, branch) }

private suspend fun Repository.switched(copy: WorkingCopy, branch: String): WorkingCopy =
    movedTo(copy, branch, api.head(branch) ?: throw GitHubFailure.NotAllowed())

private suspend fun Repository.movedTo(copy: WorkingCopy, branch: String, head: String): WorkingCopy {
    val files = if (head == copy.base) copy.files else api.files(api.commit(head).tree)
    return copy.movedTo(branch, head, files) ?: throw GitHubFailure.NotCommitted()
}

/** Makes the branch [name] on GitHub at [at], a branch, tag or commit, or else where the copy stands; where [switch], the copy goes there. */
suspend fun Repository.makeBranch(name: String, at: String?, switch: Boolean) = change { copy ->
    val head = standsAt(copy, at)
    // Where the copy can't go there, no branch is left behind.
    val there = if (switch) movedTo(copy, name, head) else copy
    api.makeBranch(name, head)
    there
}

suspend fun Repository.makeTag(name: String, at: String?) = change { copy ->
    api.makeTag(name, standsAt(copy, at))
    copy
}

/** The commit [at] names, or else the one [copy] stands on; a repository without a commit has none to give. */
private suspend fun Repository.standsAt(copy: WorkingCopy, at: String?): String =
    at?.let { api.commitAt(it) } ?: copy.base ?: throw GitHubFailure.NotCommitted()

/** Deletes [branch] on GitHub; where it has commits the copy's branch does not have, only by [force]. */
suspend fun Repository.deleteBranch(branch: String, force: Boolean) {
    if (!force) {
        val tip = api.head(branch) ?: throw GitHubFailure.NotAllowed()
        if (copy.base?.let { api.beside(it, tip).ahead } != 0) throw GitHubFailure.NotMerged()
    }
    api.deleteBranch(branch)
}

suspend fun Repository.deleteTag(name: String) = api.deleteTag(name)

suspend fun Repository.renameBranch(branch: String, to: String) = change { copy ->
    api.renameBranch(branch, to)
    if (copy.link.branch == branch) copy.copy(link = copy.link.copy(branch = to)) else copy
}

suspend fun Repository.branches(): List<Named> = api.branches()

/** The branch GitHub takes for the repository's main one. */
suspend fun Repository.defaultBranch(): String = api.defaultBranch()

suspend fun Repository.tags(): List<Named> = api.tags()
