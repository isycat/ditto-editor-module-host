package com.isycat.ditto.github

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * The work on a project in a repository on [gitHub]: what is saved and staged is its working copy's, and a
 * commit goes to the branch on GitHub at once, so there is nothing to push.
 */
class GitHubBackend(private val gitHub: GitHub) : GitBackend {
    // The history read last of each repository, for as many commits and at the commit it was read at.
    private val histories = mutableMapOf<String, History>()

    // The branches and tags read last of each repository.
    private val names = mutableMapOf<String, Names>()

    // How many commits GitHub had more when last asked, by repository.
    private val behind = mutableMapOf<String, Int>()

    override suspend fun findRepoRoot(directory: String): String? =
        GitHubPlace.of(directory)?.takeIf { gitHub.repository(it.name) != null }?.copy(path = "")?.toString()

    override suspend fun snapshot(repoRoot: String, projectDir: String, commitLimit: Int): GitRepoSnapshot {
        val repository = repository(repoRoot)
        val history = historyOf(repoRoot, repository, commitLimit)
        val names = namesOf(repoRoot, repository)
        val copy = repository.copy
        return GitRepoSnapshot(
            repoRoot = repoRoot,
            projectSubdir = checkNotNull(GitHubPlace.of(projectDir)).path,
            branch = copy.link.branch,
            detachedHash = null,
            upstream = null,
            remoteUrl = repoRoot,
            ahead = 0,
            behind = behind[repoRoot] ?: 0,
            merging = copy.merging != null,
            changes = changesIn(copy),
            branches = names?.branches.orEmpty().map {
                GitBranch(it.name, isCurrent = it.name == copy.link.branch, isRemote = false, tipHash = it.sha)
            },
            tags = names?.tags.orEmpty().map { GitTag(it.name, it.sha) },
            commits = history?.commits.orEmpty().map { it.told(namesAt(it.sha, copy, names)) },
            hasMoreCommits = history?.more == true,
            onGitHub = copy.link.name,
            historyRead = history != null,
            branchesRead = names != null,
            reverting = copy.reverting != null,
            mainBranch = names?.main,
        )
    }

    /** The commits the copy stands on, read anew once it stands on another; null while there is no access to read them. */
    private suspend fun historyOf(repoRoot: String, repository: Repository, count: Int): History? {
        val base = repository.copy.base
        histories[repoRoot]?.takeIf { it.base == base && it.count >= count }?.let { return it }
        return try {
            val (commits, more) = repository.history(count)
            History(base, count, commits, more).also { histories[repoRoot] = it }
        } catch (_: GitHubFailure) {
            histories[repoRoot]
        }
    }

    /** The branches and tags, read anew after a fetch or a change of them; null while there is no access to read them. */
    private suspend fun namesOf(repoRoot: String, repository: Repository): Names? = names[repoRoot] ?: try {
        Names(repository.branches(), repository.tags(), repository.defaultBranch()).also { names[repoRoot] = it }
    } catch (_: GitHubFailure) {
        null
    }

    /** The branch worked on first, at the commit it is at here, then the others and the tags there. */
    private fun namesAt(sha: String, copy: WorkingCopy, names: Names?): List<GitRef> =
        listOfNotNull(GitRef(copy.link.branch, GitRefKind.LOCAL_BRANCH).takeIf { sha == copy.base }) +
            names?.branches.orEmpty().filter { it.sha == sha && it.name != copy.link.branch }
                .map { GitRef(it.name, GitRefKind.LOCAL_BRANCH) } +
            names?.tags.orEmpty().filter { it.sha == sha }.map { GitRef(it.name, GitRefKind.TAG) }

    private class History(val base: String?, val count: Int, val commits: List<Commit>, val more: Boolean)

    private class Names(val branches: List<Named>, val tags: List<Named>, val main: String)

    override suspend fun readFile(repoRoot: String, repoRelativePath: String, revision: String?): String? = try {
        repository(repoRoot).run {
            when (revision) {
                null -> read(repoRelativePath)
                "HEAD" -> committed(repoRelativePath)
                THEIRS_MERGED, THEIRS_REVERTED -> theirs(repoRelativePath)
                else -> read(repoRelativePath, revision)
            }
        }
    } catch (_: GitHubFailure) {
        null
    }

    override suspend fun commitFiles(repoRoot: String, hash: String): List<GitCommitFile> = try {
        repository(repoRoot).changed(hash).map { GitCommitFile(it.path, it.how.kind(), it.from) }
    } catch (_: GitHubFailure) {
        emptyList()
    }

    override suspend fun run(repoRoot: String, op: GitOp): GitActionResult {
        val repository = repository(repoRoot)
        whyNot(op, repository.copy)?.let { return GitActionResult.NotOnGitHub(it) }
        return try {
            repository.does(repoRoot, op)
            GitActionResult.Ok()
        } catch (failed: GitHubFailure) {
            if (failed is GitHubFailure.Moved) behind[repoRoot] = maxOf(1, behind[repoRoot] ?: 0)
            GitActionResult.NotOnGitHub(failed)
        } finally {
            if (!op.staysHere()) names -= repoRoot
        }
    }

    /** Why [op] can't be done on [copy] as it stands, before GitHub is asked anything. */
    private fun whyNot(op: GitOp, copy: WorkingCopy): GitHubFailure? = when {
        op !is GitOp.Commit && op != GitOp.Pull -> null
        copy.conflicts.isNotEmpty() -> GitHubFailure.SideToChoose()
        op == GitOp.Pull || copy.merging != null || copy.staged.isNotEmpty() -> null
        else -> GitHubFailure.NothingStaged()
    }

    private suspend fun Repository.does(repoRoot: String, op: GitOp) {
        when (op) {
            is GitOp.Stage -> change { it.stage(op.paths) }
            is GitOp.Unstage -> change { it.unstage(op.paths) }
            is GitOp.Discard -> change { it.discard(op.paths + op.untracked) }
            is GitOp.ResolveConflict -> change {
                it.resolve(op.path, ours = op.resolution == ConflictResolution.OURS).stage(listOf(op.path))
            }
            is GitOp.Commit -> commit(op.message)
            GitOp.Fetch -> behind[repoRoot] = behind()
            GitOp.Pull -> {
                update()
                behind -= repoRoot
            }
            // A commit is on GitHub as soon as it is made.
            GitOp.Push -> Unit
            is GitOp.SwitchBranch -> {
                switchTo(op.branch)
                behind -= repoRoot
            }
            is GitOp.CreateBranch -> makeBranch(op.name, op.startPoint, op.checkout)
            is GitOp.DeleteBranch -> deleteBranch(op.name, op.force)
            is GitOp.RenameBranch -> renameBranch(op.oldName, op.newName)
            is GitOp.MergeBranch -> merge(op.branch)
            GitOp.AbortMerge, GitOp.AbortRevert -> change(WorkingCopy::undone)
            is GitOp.CreateTag -> makeTag(op.name, op.target)
            is GitOp.DeleteTag -> deleteTag(op.name)
            is GitOp.RevertCommit -> revert(op.hash)
            is GitOp.CheckoutRemoteBranch, is GitOp.Stash, is GitOp.SetRemote -> error("$op is not done on GitHub")
        }
    }

    override fun watchRepo(repoRoot: String): Flow<Unit> = emptyFlow()

    private suspend fun repository(root: String): Repository =
        checkNotNull(GitHubPlace.of(root)?.let { gitHub.repository(it.name) }) { "$root is not connected here" }
}

/** Whether this changes the copy here and nothing on GitHub. */
private fun GitOp.staysHere() = when (this) {
    is GitOp.Stage, is GitOp.Unstage, is GitOp.Discard, is GitOp.ResolveConflict, GitOp.AbortMerge, GitOp.AbortRevert -> true
    else -> false
}

private fun Commit.told(refs: List<GitRef>) =
    GitCommit(sha, sha.take(SHORT_HASH), parents, author, date, message.lineSequence().first(), refs)

private fun Changed.How.kind() = when (this) {
    Changed.How.ADDED -> ChangeKind.ADDED
    Changed.How.MODIFIED -> ChangeKind.MODIFIED
    Changed.How.REMOVED -> ChangeKind.DELETED
    Changed.How.RENAMED -> ChangeKind.RENAMED
}

private const val SHORT_HASH = 7

private fun changesIn(copy: WorkingCopy): List<GitChange> {
    fun kindOf(path: String, gone: Boolean, new: ChangeKind) = when {
        gone -> ChangeKind.DELETED
        path in copy.files -> ChangeKind.MODIFIED
        else -> new
    }
    val staged = copy.staged.map { (path, edit) -> GitChange(path, kindOf(path, edit.blob == null, ChangeKind.ADDED), staged = true) }
    val edited = copy.edited.map { (path, edit) ->
        val kind = if (path in copy.conflicts) ChangeKind.CONFLICTED else kindOf(path, edit.blob == null, ChangeKind.UNTRACKED)
        GitChange(path, kind, staged = false)
    }
    // Of a merge, the file as it is here stands until a side is chosen: no edit of it.
    val waiting = (copy.conflicts - copy.edited.keys).keys.map { GitChange(it, ChangeKind.CONFLICTED, staged = false) }
    return (staged + edited + waiting).sortedBy(GitChange::path)
}

/** Git for a project where it is: GitHub's for one in a repository there ([gitHub]), git on this computer for any other ([local]). */
class GitWhereItIs(private val local: GitBackend?, private val gitHub: GitBackend) : GitBackend {
    private fun of(place: String): GitBackend? = if (isOnGitHub(place)) gitHub else local

    private fun its(root: String): GitBackend = checkNotNull(of(root)) { "no git for $root" }

    override suspend fun findRepoRoot(directory: String): String? = of(directory)?.findRepoRoot(directory)

    override suspend fun snapshot(repoRoot: String, projectDir: String, commitLimit: Int): GitRepoSnapshot =
        its(repoRoot).snapshot(repoRoot, projectDir, commitLimit)

    override suspend fun readFile(repoRoot: String, repoRelativePath: String, revision: String?): String? =
        its(repoRoot).readFile(repoRoot, repoRelativePath, revision)

    override suspend fun commitFiles(repoRoot: String, hash: String): List<GitCommitFile> = its(repoRoot).commitFiles(repoRoot, hash)

    override suspend fun run(repoRoot: String, op: GitOp): GitActionResult = its(repoRoot).run(repoRoot, op)

    override fun watchRepo(repoRoot: String): Flow<Unit> = its(repoRoot).watchRepo(repoRoot)
}
