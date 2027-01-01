package com.isycat.ditto.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.shown
import toolkit.shell.ChildProcess
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.milliseconds

/** git could not be set up in a directory: its own words, [reason]. */
class GitSetUpFailed(val reason: String) : Exception(reason)

/**
 * Repositories on this computer, worked on with the system's [git], on [on]. It never asks for anything in a terminal
 * (`GIT_TERMINAL_PROMPT=0`), and names come as they are (`core.quotepath=false`).
 */
class LocalGit(private val git: String = "git", private val on: CoroutineContext = Dispatchers.IO) : GitBackend {
    override suspend fun findRepoRoot(directory: String): String? = withContext(on) { rootOf(FilePath.of(directory))?.shown }

    /**
     * Makes [directory] a repository where it is in none, has git ignore files named as each of [ignored], and sets
     * `origin` where [setup] has one. Throws [GitSetUpFailed].
     */
    suspend fun setUp(directory: FilePath, setup: ProjectGitSetup, ignored: List<String> = emptyList()) = withContext(on) {
        fun done(result: GitActionResult) {
            if (result is GitActionResult.Failed) throw GitSetUpFailed(result.reason)
        }
        if (rootOf(directory) == null) done(runAction(directory, listOf("init")))
        try {
            ignore(directory.resolve(GITIGNORE), ignored)
        } catch (failed: FileProblem) {
            throw GitSetUpFailed(failed.message ?: GITIGNORE)
        }
        setup.remoteUrl?.takeIf(String::isNotBlank)?.let { done(setRemote(directory, it)) }
    }

    override suspend fun snapshot(repoRoot: String, projectDir: String, commitLimit: Int): GitRepoSnapshot = withContext(on) {
        val root = Disk.realPath(FilePath.of(repoRoot))
        val projectSubdir = computeSubdir(root, Disk.realPath(FilePath.of(projectDir)))
        val statusResult = exec(root, listOf("status", "--porcelain=v2", "--branch", "--untracked-files=all", "-z"))
        val parsedStatus = GitOutput.parseStatusV2(if (statusResult.code == 0) statusResult.stdout else "")
        suspend fun stands(head: String) = exec(root, listOf("rev-parse", "-q", "--verify", head)).code == 0
        val remoteUrl = exec(root, listOf("remote", "get-url", ORIGIN))
            .takeIf { it.code == 0 }?.stdout?.trim()?.ifEmpty { null }
        val branches = readBranches(root)
        val remoteNames = branches.filter { it.isRemote }.mapTo(LinkedHashSet()) { it.name }
        val tags = readTags(root)
        val (commits, hasMore) = readCommits(root, commitLimit.coerceAtLeast(1), remoteNames)
        GitRepoSnapshot(
            repoRoot = root.shown,
            projectSubdir = projectSubdir,
            branch = parsedStatus.branch,
            detachedHash = parsedStatus.detachedHash,
            upstream = parsedStatus.upstream,
            remoteUrl = remoteUrl,
            ahead = parsedStatus.ahead,
            behind = parsedStatus.behind,
            merging = stands("MERGE_HEAD"),
            reverting = stands("REVERT_HEAD"),
            changes = parsedStatus.changes,
            branches = branches,
            tags = tags,
            commits = commits,
            hasMoreCommits = hasMore,
        )
    }

    override suspend fun commitFiles(repoRoot: String, hash: String): List<GitCommitFile> = withContext(on) {
        val result = exec(FilePath.of(repoRoot), listOf("diff-tree", "--no-commit-id", "--name-status", "-r", "-M", "--root", "-z", hash))
        if (result.code != 0) return@withContext emptyList()
        GitOutput.parseCommitFiles(result.stdout)
    }

    override suspend fun run(repoRoot: String, op: GitOp): GitActionResult = withContext(on) {
        val root = FilePath.of(repoRoot)
        when (op) {
            is GitOp.Stage -> if (op.paths.isEmpty()) GitActionResult.Ok() else runAction(root, listOf("add", "--") + op.paths)
            is GitOp.Unstage -> unstage(root, op.paths)
            is GitOp.Discard -> discard(root, op.paths, op.untracked)
            is GitOp.Commit -> runAction(root, listOf("commit", "-m", op.message))
            is GitOp.SwitchBranch -> runAction(root, listOf("checkout", op.branch))
            is GitOp.CheckoutRemoteBranch -> checkoutRemote(root, op.remoteBranch)
            is GitOp.CreateBranch -> {
                val args = if (op.checkout) listOf("checkout", "-b", op.name) else listOf("branch", op.name)
                runAction(root, args + listOfNotNull(op.startPoint))
            }
            is GitOp.DeleteBranch -> runAction(root, listOf("branch", if (op.force) "-D" else "-d", op.name))
            is GitOp.RenameBranch -> runAction(root, listOf("branch", "-m", op.oldName, op.newName))
            is GitOp.MergeBranch -> runAction(root, listOf("merge", "--no-edit", op.branch))
            GitOp.AbortMerge -> runAction(root, listOf("merge", "--abort"))
            GitOp.AbortRevert -> runAction(root, listOf("revert", "--abort"))
            is GitOp.ResolveConflict -> resolveConflict(root, op.path, op.resolution)
            is GitOp.Stash -> runAction(
                root,
                listOf("stash", "push", "--include-untracked") +
                    op.message?.takeIf(String::isNotBlank)?.let { listOf("-m", it) }.orEmpty(),
            )
            is GitOp.CreateTag -> runAction(root, listOf("tag", op.name) + listOfNotNull(op.target))
            is GitOp.DeleteTag -> runAction(root, listOf("tag", "-d", op.name))
            is GitOp.RevertCommit -> runAction(root, listOf("revert", "--no-edit", op.hash))
            GitOp.Fetch -> runAction(root, listOf("fetch", "--prune", "--tags"))
            GitOp.Pull -> runAction(root, listOf("pull", "--no-edit"))
            GitOp.Push -> push(root)
            is GitOp.SetRemote -> setRemote(root, op.url)
        }
    }

    override suspend fun readFile(repoRoot: String, repoRelativePath: String, revision: String?): String? = withContext(on) {
        val root = FilePath.of(repoRoot)
        if (revision == null) {
            val file = inside(root, repoRelativePath)?.takeIf { Disk.kind(it) == FileKind.FILE } ?: return@withContext null
            runCatching { Disk.read(file).decodeToString() }.getOrNull()
        } else {
            exec(root, listOf("show", "$revision:${repoRelativePath.replace('\\', '/')}")).takeIf { it.code == 0 }?.stdout
        }
    }

    override fun watchRepo(repoRoot: String): Flow<Unit> = watchRepo(repoRoot) {}

    internal fun watchRepo(repoRoot: String, onReady: () -> Unit): Flow<Unit> = flow {
        gitDirectory(FilePath.of(repoRoot))?.let { emitAll(gitChanges(it, onReady).settled()) }
    }

    /** The repository [directory] is in, unless that one ignores it. */
    private suspend fun rootOf(directory: FilePath): FilePath? {
        if (Disk.kind(directory) != FileKind.DIRECTORY) return null
        val here = Disk.realPath(directory)
        val said = exec(here, listOf("rev-parse", "--show-toplevel")).takeIf { it.code == 0 }?.stdout?.trim()?.ifEmpty { null } ?: return null
        val root = FilePath.of(said).let { runCatching { Disk.realPath(it) }.getOrDefault(it) }
        val subdir = computeSubdir(root, here)
        return root.takeUnless { subdir.isNotEmpty() && exec(root, listOf("check-ignore", "-q", "--", subdir)).code == 0 }
    }

    private fun ignore(file: FilePath, names: List<String>) {
        val before = if (Disk.kind(file) == null) "" else Disk.read(file).decodeToString()
        val there = before.lineSequence().mapTo(HashSet()) { it.trim() }
        val missing = names.filter { it !in there }
        if (missing.isEmpty()) return
        val start = if (before.isEmpty() || before.endsWith("\n")) before else "$before\n"
        Disk.write(file, (start + missing.joinToString("") { "$it\n" }).encodeToByteArray())
    }

    private suspend fun unstage(root: FilePath, paths: List<String>): GitActionResult {
        if (paths.isEmpty()) return GitActionResult.Ok()
        val hasHead = exec(root, listOf("rev-parse", "--verify", "HEAD")).code == 0
        return if (hasHead) {
            runAction(root, listOf("reset", "HEAD", "--") + paths)
        } else {
            runAction(root, listOf("rm", "--cached", "-r", "--") + paths)
        }
    }

    private suspend fun discard(root: FilePath, paths: List<String>, untracked: List<String>): GitActionResult {
        if (paths.isNotEmpty()) {
            val res = runAction(root, listOf("checkout", "--") + paths)
            if (res is GitActionResult.Failed) return res
        }
        // By git, which deletes what is read-only on Windows too, as the objects of a repository among them are.
        val real = Disk.realPath(root)
        val gone = untracked.filter { inside(real, it) != null }
        return if (gone.isEmpty()) GitActionResult.Ok() else runAction(real, listOf("--literal-pathspecs", "clean", "-ffdq", "--") + gone)
    }

    private suspend fun checkoutRemote(root: FilePath, remoteBranch: String): GitActionResult {
        val local = remoteBranch.substringAfter('/')
        val existsLocally = exec(root, listOf("show-ref", "--verify", "--quiet", "refs/heads/$local")).code == 0
        return if (existsLocally) {
            runAction(root, listOf("checkout", local))
        } else {
            runAction(root, listOf("checkout", "-b", local, "--track", remoteBranch))
        }
    }

    private suspend fun resolveConflict(root: FilePath, path: String, resolution: ConflictResolution): GitActionResult {
        val flag = if (resolution == ConflictResolution.OURS) "--ours" else "--theirs"
        val picked = runAction(root, listOf("checkout", flag, "--", path))
        return if (picked is GitActionResult.Failed) picked else runAction(root, listOf("add", "--", path))
    }

    private suspend fun push(root: FilePath): GitActionResult {
        val hasUpstream = exec(root, listOf("rev-parse", "--abbrev-ref", "--symbolic-full-name", "@{u}")).code == 0
        val branch = if (hasUpstream) {
            null
        } else {
            exec(root, listOf("symbolic-ref", "--short", "HEAD")).takeIf { it.code == 0 }?.stdout?.trim()?.ifEmpty { null }
        }
        return if (branch != null) runAction(root, listOf("push", "-u", ORIGIN, branch)) else runAction(root, listOf("push"))
    }

    private suspend fun setRemote(root: FilePath, url: String): GitActionResult {
        val existing = exec(root, listOf("remote", "get-url", ORIGIN))
        val verb = if (existing.code == 0) "set-url" else "add"
        return runAction(root, listOf("remote", verb, ORIGIN, url))
    }

    private suspend fun gitDirectory(root: FilePath): FilePath? = withContext(on) {
        exec(root, listOf("rev-parse", "--git-dir")).takeIf { it.code == 0 }?.stdout?.trim()?.ifEmpty { null }?.let(root::resolve)
    }

    private suspend fun readBranches(root: FilePath): List<GitBranch> {
        val format = "%(HEAD)%00%(refname:short)%00%(refname)%00%(upstream:short)%00%(upstream:track)%00%(objectname:short)%00%(symref)"
        val result = exec(root, listOf("for-each-ref", "--format=$format", "refs/heads", "refs/remotes"))
        return if (result.code == 0) GitOutput.parseBranches(result.stdout) else emptyList()
    }

    private suspend fun readTags(root: FilePath): List<GitTag> {
        val format = "%(refname:short)%00%(objectname:short)%00%(creatordate:iso-strict)"
        val result = exec(root, listOf("for-each-ref", "--sort=-creatordate", "--format=$format", "refs/tags"))
        return if (result.code == 0) GitOutput.parseTags(result.stdout) else emptyList()
    }

    private suspend fun readCommits(root: FilePath, commitLimit: Int, remoteNames: Set<String>): Pair<List<GitCommit>, Boolean> {
        val result = exec(
            root,
            listOf(
                "log",
                "--all",
                "--topo-order",
                "-n",
                (commitLimit + 1).toString(),
                "--format=%H%x00%h%x00%P%x00%an%x00%aI%x00%s%x00%D%x1e",
            ),
        )
        if (result.code != 0) return emptyList<GitCommit>() to false
        val all = GitOutput.parseCommits(result.stdout, remoteNames)
        return all.take(commitLimit) to (all.size > commitLimit)
    }

    private suspend fun runAction(root: FilePath, args: List<String>): GitActionResult {
        val result = exec(root, args)
        return if (result.code == 0) {
            GitActionResult.Ok(result.stdout.trim().ifEmpty { null })
        } else {
            val detail = listOf(result.stderr.trim(), result.stdout.trim())
                .filter { it.isNotEmpty() }
                .joinToString("\n")
                .ifEmpty { "exit ${result.code}" }
            GitActionResult.Failed(detail)
        }
    }

    private suspend fun exec(directory: FilePath, args: List<String>): ExecResult = coroutineScope {
        val command = listOf(git, "-c", "core.quotepath=false", "-c", "i18n.logOutputEncoding=UTF-8") + args
        val process = ChildProcess.start(command, directory, mapOf("GIT_TERMINAL_PROMPT" to "0"))
            ?: return@coroutineScope ExecResult(code = -1, stdout = "", stderr = git)
        process.closeInput()
        // Beside its output: git stands still once either is full.
        val errors = async(Dispatchers.IO) { textOf(process::readErrors) }
        val output = textOf(process::read)
        ExecResult(process.waitFor(), output, errors.await()).also { process.close() }
    }

    /** All [read] gives, to its end. */
    private fun textOf(read: (ByteArray) -> Int): String {
        var bytes = ByteArray(8 * 1024)
        val piece = ByteArray(8 * 1024)
        var length = 0
        while (true) {
            val count = read(piece)
            if (count < 0) return bytes.decodeToString(0, length)
            if (length + count > bytes.size) bytes = bytes.copyOf(maxOf(bytes.size * 2, length + count))
            piece.copyInto(bytes, length, 0, count)
            length += count
        }
    }

    private fun inside(root: FilePath, relative: String): FilePath? {
        val real = Disk.realPath(root)
        return real.resolve(relative).takeIf { it != real && it.startsWith(real) }
    }

    private fun computeSubdir(repoRoot: FilePath, projectDir: FilePath): String =
        if (repoRoot == projectDir || !projectDir.startsWith(repoRoot)) "" else projectDir.relativeTo(repoRoot) + "/"

    private class ExecResult(val code: Int, val stdout: String, val stderr: String)

    private companion object {
        const val ORIGIN = "origin"
        const val GITIGNORE = ".gitignore"
    }
}

/** The files right in git's own directory whose change is a change of the repository's state; all under `refs` are as well. */
internal val GIT_STATE = setOf("HEAD", "index", "MERGE_HEAD", "REVERT_HEAD", "packed-refs", "ORIG_HEAD")

/** What in [gitDirectory] a change of the repository's state writes changed, each time it does; [ready] once it is watched. */
internal expect fun gitChanges(gitDirectory: FilePath, ready: () -> Unit): Flow<Unit>

/** One of several close together: git writes many files for one command. */
private fun Flow<Unit>.settled(): Flow<Unit> = channelFlow {
    var pending: Job? = null
    collect {
        pending?.cancel()
        pending = launch {
            delay(300.milliseconds)
            send(Unit)
        }
    }
}
