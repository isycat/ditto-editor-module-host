package com.isycat.ditto.github

/**
 * Merges [branch] into the copy's, by whole files. Where no file changed on both sides it is on GitHub at once; else each
 * such file waits for a side to be chosen, and the next commit finishes the merge.
 */
suspend fun Repository.merge(branch: String) = change { copy ->
    val base = standing(copy)
    val theirs = api.head(branch) ?: throw GitHubFailure.NotAllowed()
    val beside = api.beside(base, theirs)
    when {
        beside.ahead == 0 -> copy
        beside.common == base -> {
            api.move(copy.link.branch, theirs)
            copy.copy(base = theirs, files = api.files(api.commit(theirs).tree))
        }
        else -> {
            val files = api.files(api.commit(theirs).tree)
            val taken = copy.taking(from = api.files(api.commit(beside.common).tree), to = files)
                .copy(merging = Merging(branch, theirs, files.values.toSet()))
            finished(taken, "Merge branch '$branch' into ${copy.link.branch}")
        }
    }
}

/** Takes back what the commit [sha] changed, in a commit of its own; a file changed since waits for a side to be chosen. */
suspend fun Repository.revert(sha: String) = change { copy ->
    standing(copy)
    val undone = api.commit(sha)
    val before = undone.parents.firstOrNull()?.let { api.files(api.commit(it).tree) }.orEmpty()
    val taken = copy.taking(from = api.files(undone.tree), to = before)
    val message = "Revert \"${undone.message.lineSequence().first()}\"\n\nThis reverts commit $sha."
    if (taken.clean) copy else finished(taken.copy(reverting = sha), message)
}

/** The commit [copy] stands on, which is to have no edits and be the branch's newest. */
private suspend fun Repository.standing(copy: WorkingCopy): String {
    val base = copy.base?.takeIf { copy.clean } ?: throw GitHubFailure.NotCommitted()
    if (api.head(copy.link.branch) != base) throw GitHubFailure.Moved()
    return base
}

/** [copy] committed at once where no side is to be chosen in it. */
private suspend fun Repository.finished(copy: WorkingCopy, message: String) =
    if (copy.conflicts.isEmpty()) committed(copy, message) else copy
