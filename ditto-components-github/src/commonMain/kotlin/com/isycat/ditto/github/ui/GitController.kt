package com.isycat.ditto.github.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.isycat.ditto.github.GitBackend
import com.isycat.ditto.github.GitChange
import com.isycat.ditto.github.GitCommit
import com.isycat.ditto.github.GitCommitFile
import com.isycat.ditto.github.GitHub
import com.isycat.ditto.github.GitHubBackend
import com.isycat.ditto.github.GitRepoSnapshot
import com.isycat.ditto.github.GitWhereItIs
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The panel's three lists. */
enum class GitTab { CHANGES, BRANCHES, HISTORY }

/** What to do with unsaved or uncommitted changes before switching branches. */
enum class DirtySwitchChoice { SAVE_AND_SWITCH, STASH_AND_SWITCH, DISCARD_AND_SWITCH }

/** What the git panel asks before it goes on ([GitLayer]). */
sealed interface GitDialogState {
    data class DirtySwitch(val branch: String, val isRemote: Boolean) : GitDialogState

    data class NewBranch(val startPoint: String?) : GitDialogState

    data class RenameBranch(val oldName: String) : GitDialogState

    data class DeleteBranch(val name: String) : GitDialogState

    data class NewTag(val target: String?) : GitDialogState

    data class DeleteTag(val name: String) : GitDialogState

    data class DiscardConfirm(val item: GitItem, val change: GitChange) : GitDialogState

    data class RevertConfirm(val commit: GitCommit) : GitDialogState

    /** Access to the repository at [repoRoot] is asked of GitHub again, and then [again] does what needed it. */
    data class SignIn(val repoRoot: String, val again: () -> Unit) : GitDialogState

    /** Whether to let go of the [repository] on GitHub, with [uncommitted] changes in its copy here. */
    data class Disconnect(val repository: String, val uncommitted: Int) : GitDialogState

    data class AddRemote(val currentUrl: String?) : GitDialogState
}

/**
 * The state of git in [program]: the repository of the project in front, read again as it changes, what the panel shows of
 * it, and the repositories on GitHub that are connected. It has git where the project is: [local] on this computer
 * ([com.isycat.ditto.github.LocalGit]; null where there is none, as in a browser) and [gitHub] for what is open from there.
 * Changes put aside before a switch of branches are named [stashMessage]. A document that is no project is left alone,
 * as is a project in no repository.
 */
class GitController(
    val program: GitProgram,
    local: GitBackend?,
    val gitHub: GitHub? = null,
    internal val stashMessage: String = "Put aside before switching",
) {
    internal val backend: GitBackend? = gitHub?.let { GitWhereItIs(local, GitHubBackend(it)) } ?: local

    /** Whether signing in to GitHub is offered where this program runs: its address answers ([GitLayer] finds out). */
    var gitHubOffered: Boolean by mutableStateOf(false)
        internal set

    /** The repository being connected, or null. */
    internal var connecting: GitHubConnecting? by mutableStateOf(null)

    /** What a page waits for an answer to: where a document is saved ([SavedInPage]). */
    internal var saveQuestion: SaveQuestion? by mutableStateOf(null)

    /** Currently active tab in the panel. */
    var selectedTab: GitTab by mutableStateOf(GitTab.CHANGES)

    /** Latest immutable snapshot of the active Git project, or null when inactive or still loading. */
    var snapshot: GitRepoSnapshot? by mutableStateOf(null)
        internal set

    /** Whether a Git mutation or refresh is currently running off the UI thread. */
    var busy: Boolean by mutableStateOf(false)
        internal set

    /** Latest problem message shown in the panel's status banner until dismissed or cleared by a successful op. */
    var problem: String? by mutableStateOf(null)

    /** Draft commit message held in the Changes tab. */
    var commitDraft: String by mutableStateOf("")

    /** Number of commits currently loaded in the History tab; grows in pages on "Load more". */
    var commitPage: Int by mutableIntStateOf(COMMIT_PAGE)
        internal set

    /** Commit hash currently expanded in the History tab, or null. */
    var selectedCommitHash: String? by mutableStateOf(null)
        internal set

    /** Repository-relative path whose changes is currently expanded in the Changes tab, or null. */
    var expandedDiffPath: String? by mutableStateOf(null)
        internal set

    /** `(hash, path)` currently expanded for changes inside the History tab, or null. */
    var expandedCommitFile: Pair<String, String>? by mutableStateOf(null)
        internal set

    /** Active modal confirmation or input dialog opened from the Git panel, or null. */
    var pendingDialog: GitDialogState? by mutableStateOf(null)

    /** Per-SHA cache of changed files inside historical commits (bounded). */
    internal val commitFilesBySha = mutableStateMapOf<String, List<GitCommitFile>>()

    /** Per-key cache of value changes (bounded). */
    internal val diffsByKey = mutableStateMapOf<String, List<GitValueChange>>()

    /** Keys whose diff or commit-file lookup is currently in flight. */
    internal val loadingKeys = mutableStateMapOf<String, Boolean>()

    /** Count of snapshots loaded, for counted work tests. */
    internal var snapshotsLoaded: Int = 0
        private set

    private sealed interface RepoLookup {
        data class Found(val repoRoot: String) : RepoLookup

        data object None : RepoLookup
    }

    private val repoByRootFile = mutableStateMapOf<String, RepoLookup>()
    private val commitFileOrder = ArrayDeque<String>()
    private val diffKeyOrder = ArrayDeque<String>()
    private val refreshes = Channel<Unit>(Channel.CONFLATED)
    private val actions = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    internal var activeProject: GitProject? = null

    /**
     * The project [document] is, or is a piece of, where it is in a repository; null for a file by itself, a project in none,
     * and one not looked at yet ([serve]).
     */
    fun projectOf(document: GitDocument?): GitProject? {
        if (backend == null || document == null) return null
        val rootFile = document.project ?: return null
        val found = repoByRootFile[rootFile] as? RepoLookup.Found ?: return null
        return GitProject(rootFile, directoryOf(rootFile), fileNameOfPath(rootFile), found.repoRoot)
    }

    /** The project in front, as [projectOf] says it. */
    fun projectInFront(): GitProject? = projectOf(program.front)

    /** Has the program say that the project whose own file is [rootFile] was saved: its repository is read again at once. */
    fun onProjectSaved(rootFile: String) {
        if (backend == null) return
        if (repoByRootFile[rootFile] == RepoLookup.None) repoByRootFile.remove(rootFile)
        val active = activeProject
        if (active != null && samePath(active.rootFile, rootFile)) {
            requestRefresh()
        } else {
            enqueue { activateSavedRoot(rootFile) }
        }
    }

    /** Schedules a coalesced latest-wins refresh of the active repository snapshot. */
    fun requestRefresh() {
        if (backend != null) refreshes.trySend(Unit)
    }

    /** Follows the project in front and what changes in its repository, and does what is asked, for as long as it runs ([GitLayer] runs it). */
    suspend fun serve() {
        if (backend == null) return
        coroutineScope {
            launch { for (action in actions) action() }
            launch {
                while (isActive) {
                    refreshes.receive()
                    runRefresh()
                }
            }
            snapshotFlow { program.front?.project }.distinctUntilChanged().collectLatest { rootFile -> observeRoot(rootFile) }
        }
    }

    /** Reads the repository of [document] at once, where nothing runs [serve]. */
    suspend fun syncNow(document: GitDocument? = program.front) {
        if (backend == null || document == null) return
        val rootFile = document.project
        val repoRoot = rootFile?.let { resolveRoot(it) }
        if (rootFile == null || repoRoot == null) {
            activeProject = null
            snapshot = null
            return
        }
        activeProject = GitProject(rootFile, directoryOf(rootFile), fileNameOfPath(rootFile), repoRoot)
        runRefresh()
    }

    internal suspend fun runRefresh() {
        val activeBackend = backend ?: return
        val repo = activeProject ?: projectInFront() ?: return
        snapshot = activeBackend.snapshot(repo.repoRoot, repo.projectDir, commitPage)
        snapshotsLoaded++
        invalidateWorktreeDiffs()
        refreshExpandedDiff(repo)
    }

    internal fun enqueue(block: suspend () -> Unit) {
        actions.trySend(block)
    }

    internal fun cacheCommitFiles(sha: String, files: List<GitCommitFile>) {
        if (sha !in commitFilesBySha) {
            commitFileOrder.addLast(sha)
            while (commitFileOrder.size > commitPage) commitFilesBySha.remove(commitFileOrder.removeFirst())
        }
        commitFilesBySha[sha] = files
    }

    internal fun cacheDiff(key: String, changes: List<GitValueChange>) {
        if (key !in diffsByKey) {
            diffKeyOrder.addLast(key)
            while (diffKeyOrder.size > commitPage) diffsByKey.remove(diffKeyOrder.removeFirst())
        }
        diffsByKey[key] = changes
    }

    private suspend fun observeRoot(rootFile: String?) {
        val repoRoot = rootFile?.let { resolveRoot(it) }
        if (rootFile == null || repoRoot == null) {
            activeProject = null
            snapshot = null
            if (rootFile == null) problem = null
            return
        }
        activeProject = GitProject(rootFile, directoryOf(rootFile), fileNameOfPath(rootFile), repoRoot)
        commitPage = COMMIT_PAGE
        selectedCommitHash = null
        expandedDiffPath = null
        expandedCommitFile = null
        commitFilesBySha.clear()
        commitFileOrder.clear()
        diffsByKey.clear()
        diffKeyOrder.clear()
        problem = null
        runRefresh()
        backend?.watchRepo(repoRoot)?.collect { requestRefresh() }
    }

    private suspend fun activateSavedRoot(rootFile: String) {
        val resolved = resolveRoot(rootFile) ?: return
        if (activeProject?.rootFile?.let { samePath(it, rootFile) } == true) return
        val frontRoot = program.front?.project ?: return
        if (samePath(frontRoot, rootFile)) {
            activeProject = GitProject(rootFile, directoryOf(rootFile), fileNameOfPath(rootFile), resolved)
            runRefresh()
        }
    }

    private suspend fun resolveRoot(rootFile: String): String? {
        when (val cached = repoByRootFile[rootFile]) {
            is RepoLookup.Found -> return cached.repoRoot
            RepoLookup.None -> return null
            null -> Unit
        }
        val found = backend?.findRepoRoot(directoryOf(rootFile))
        repoByRootFile[rootFile] = found?.let(RepoLookup::Found) ?: RepoLookup.None
        return found
    }

    private fun invalidateWorktreeDiffs() {
        val stale = diffsByKey.keys.filter { it.startsWith(WORKTREE_DIFF_PREFIX) }
        stale.forEach {
            diffsByKey.remove(it)
            diffKeyOrder.remove(it)
        }
    }

    private suspend fun refreshExpandedDiff(repo: GitProject) {
        val openPath = expandedDiffPath ?: return
        val change = snapshot?.changes?.firstOrNull { it.path == openPath } ?: run {
            expandedDiffPath = null
            return
        }
        cacheDiff(worktreeDiffKey(openPath), changedIn(repo, change))
    }

    companion object {
        internal const val COMMIT_PAGE = 50
        private const val WORKTREE_DIFF_PREFIX = "wt:"

        internal fun worktreeDiffKey(path: String): String = "$WORKTREE_DIFF_PREFIX$path"

        internal fun commitDiffKey(hash: String, path: String): String = "$hash:$path"

        internal fun isValidRefName(name: String): Boolean {
            if (name.isEmpty() || name.any(Char::isWhitespace)) return false
            val badEdge = name.startsWith("-") || name.startsWith(".") || name.endsWith(".") || name.endsWith("/")
            return !badEdge && ".." !in name && "@{" !in name && name.none { it in INVALID_REF_CHARS }
        }

        private val INVALID_REF_CHARS = setOf('~', '^', ':', '?', '*', '[', '\\')
    }
}

private fun directoryOf(filePath: String): String {
    val norm = filePath.replace('\\', '/')
    val slash = norm.lastIndexOf('/')
    return if (slash <= 0) norm else filePath.substring(0, slash)
}

private fun fileNameOfPath(filePath: String): String = filePath.replace('\\', '/').substringAfterLast('/')

internal fun samePath(a: String, b: String): Boolean = a.replace('\\', '/').equals(b.replace('\\', '/'), ignoreCase = true)
