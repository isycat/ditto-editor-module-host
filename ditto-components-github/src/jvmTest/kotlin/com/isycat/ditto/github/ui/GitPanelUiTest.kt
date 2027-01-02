package com.isycat.ditto.github.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.isycat.ditto.github.GitActionResult
import com.isycat.ditto.github.GitBackend
import com.isycat.ditto.github.GitBranch
import com.isycat.ditto.github.GitCommit
import com.isycat.ditto.github.GitCommitFile
import com.isycat.ditto.github.GitOp
import com.isycat.ditto.github.GitRepoSnapshot
import com.isycat.ditto.github.LocalGit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The panel for a project in a repository on this computer, worked on with the system's git. */
@OptIn(ExperimentalTestApi::class)
class GitPanelUiTest {
    private val directory = Files.createTempDirectory("git-panel").toRealPath().toFile()

    @AfterTest
    fun removeFiles() {
        directory.deleteRecursively()
    }

    private fun git(dir: File, vararg args: String) {
        val builder = ProcessBuilder(listOf("git") + args).directory(dir).redirectErrorStream(true)
        builder.environment()["GIT_TERMINAL_PROMPT"] = "0"
        val process = builder.start()
        val out = process.inputStream.bufferedReader().use { it.readText() }
        assertEquals(0, process.waitFor(), "git ${args.joinToString(" ")} failed: $out")
    }

    private fun write(dir: File, depth: String) = planFiles(depth).forEach { (name, text) -> dir.resolve(name).writeText(text) }

    private fun project(name: String): File {
        val dir = directory.resolve(name).apply { mkdirs() }
        git(dir, "init", "-b", "main")
        git(dir, "config", "user.name", "Tester")
        git(dir, "config", "user.email", "tester@example.com")
        git(dir, "config", "core.autocrlf", "false")
        write(dir, "10 mm")
        git(dir, "add", "-A")
        git(dir, "commit", "-m", "First")
        return dir
    }

    /** Waits until [holds], while git works beside the window. */
    private fun ComposeUiTest.until(what: String, holds: () -> Boolean) {
        waitUntil(what, timeoutMillis = 30_000) { holds() }
        waitForIdle()
    }

    private fun Plans.openIn(dir: File) = open(dir.resolve(PLAN).path)

    private fun ComposeUiTest.tab(tab: GitTab) = onNode(hasText(tab.title()) and hasAnyAncestor(hasTestTag(GIT_TABS)))

    @Test
    fun thePanelIsThereForAProjectInARepositoryAlone() = runComposeUiTest {
        val dir = project("in-git")
        val alone = dir.resolve("alone.txt").apply { writeText("depth: 12 mm\n") }
        val without = directory.resolve("without").apply { mkdirs() }.also { write(it, "10 mm") }
        val program = Plans(local = LocalGit())
        setContent { program.Screen() }

        program.documents += Plan("Alone", "12 mm", alone.path)
        waitForIdle()
        assertNull(program.git.projectOf(program.front), "a file by itself is no project, in a repository too")
        onNodeWithTag(GIT_PANEL_CONTENT).assertDoesNotExist()

        program.openIn(dir)
        until("the project's repository is found") { program.git.snapshot != null }
        assertNotNull(program.git.projectInFront())
        onNodeWithTag(GIT_PANEL_CONTENT).assertIsDisplayed()

        program.openIn(without)
        until("the repository before is let go of") { program.git.snapshot == null }
        assertNull(program.git.projectInFront(), "a project in no repository")
        onNodeWithTag(GIT_PANEL_CONTENT).assertDoesNotExist()
    }

    @Test
    fun aPressOnAChangedFileSelectsItAndItsFoldSaysWhatChanged() = runComposeUiTest {
        val dir = project("select")
        val program = Plans(local = LocalGit()).apply { inView = true }
        setContent { program.Screen() }
        program.openIn(dir)
        until("the repository is read") { program.git.snapshot != null }
        val plan = checkNotNull(program.front)
        plan.depth = "16 mm"
        waitForIdle()
        onNode(hasText("Save") and hasAnyAncestor(hasTestTag(GIT_UNSAVED_BANNER))).performClick()
        until("the change is there") { program.git.snapshot?.changes?.any { it.path == SHELF } == true }
        onNodeWithTag("$GIT_CHANGE_ROW:$SHELF").performClick()
        waitForIdle()
        assertEquals(SHELF, program.selected)
        assertNull(program.git.expandedDiffPath)

        onNode(fold and hasAnyAncestor(hasTestTag("$GIT_CHANGE_ROW:$SHELF")), useUnmergedTree = true).performClick()
        until("what changed is read") { program.git.diffsByKey.isNotEmpty() && program.git.loadingKeys.isEmpty() }
        onNodeWithTag(GIT_DIFF_BOX).assertExists()
        for (value in listOf("10 mm", "16 mm")) {
            onNode(hasText(value) and hasAnyAncestor(hasTestTag(GIT_DIFF_BOX)), useUnmergedTree = true).assertExists()
        }
    }

    @Test
    fun aFileNothingCanBeSaidOfDoesNotUnfold() = runComposeUiTest {
        val dir = project("untold")
        dir.resolve(PHOTO).writeText("one")
        git(dir, "add", "-A")
        git(dir, "commit", "-m", "Photo")
        dir.resolve(PHOTO).writeText("two")
        write(dir, "16 mm")
        val program = Plans(local = LocalGit())
        setContent { program.Screen() }
        program.openIn(dir)
        until("both changes are there") { program.git.snapshot?.changes?.map { it.path }?.toSet() == setOf(SHELF, PHOTO) }
        fun foldOf(row: String) = onNode(fold and hasAnyAncestor(hasTestTag(row)), useUnmergedTree = true)
        foldOf("$GIT_CHANGE_ROW:$SHELF").assertExists()
        foldOf("$GIT_CHANGE_ROW:$PHOTO").assertDoesNotExist()
        onNodeWithTag("$GIT_CHANGE_ROW:$PHOTO").performClick()
        waitForIdle()
        assertNull(program.git.expandedDiffPath)
        onNodeWithTag(GIT_DIFF_BOX).assertDoesNotExist()

        tab(GitTab.HISTORY).performClick()
        waitForIdle()
        val newest = checkNotNull(program.git.snapshot?.commits?.firstOrNull())
        onNodeWithTag("$GIT_COMMIT_ROW:${newest.shortHash}").performClick()
        until("the commit's files are read") { newest.hash in program.git.commitFilesBySha }
        onNode(hasText(PHOTO)).performClick()
        waitForIdle()
        assertNull(program.git.expandedCommitFile)
        onNodeWithTag(GIT_DIFF_BOX).assertDoesNotExist()
    }

    @Test
    fun aBranchGoneToWithUnsavedChangesAsksFirstAndIsReadAgain() = runComposeUiTest {
        val dir = project("switch")
        git(dir, "checkout", "-b", "tall")
        write(dir, "24 mm")
        git(dir, "commit", "-am", "Tall")
        git(dir, "checkout", "main")
        val program = Plans(local = LocalGit())
        setContent { program.Screen() }
        program.openIn(dir)
        until("the repository is read") { program.git.snapshot != null }
        val plan = checkNotNull(program.front)
        plan.depth = "99 mm"
        waitForIdle()
        onNodeWithTag(GIT_UNSAVED_BANNER).assertExists()

        tab(GitTab.BRANCHES).performClick()
        waitForIdle()
        onNode(hasText("tall") and hasAnyAncestor(hasTestTag(GIT_BRANCH_LIST))).performClick()
        waitForIdle()
        onNodeWithTag(GIT_DIALOG).assertExists()
        onNodeWithText("Discard & switch").performClick()
        until("the branch is gone to") { program.git.snapshot?.branch == "tall" && !program.git.busy }
        assertFalse(plan.dirty)
        assertEquals("24 mm", plan.depth)

        tab(GitTab.HISTORY).performClick()
        waitForIdle()
        val newest = checkNotNull(program.git.snapshot?.commits?.firstOrNull())
        onNodeWithTag("$GIT_COMMIT_ROW:${newest.shortHash}").performClick()
        until("the commit's files are read") { newest.hash in program.git.commitFilesBySha }
        onNodeWithText("Copy hash").performClick()
        waitForIdle()
        assertEquals(listOf("Copied ${newest.shortHash}"), program.told)
    }

    @Test
    fun aLongHistoryIsNoMoreWorkThanAShortOne() {
        val short = historyOf(10)
        val long = historyOf(1000)
        assertEquals(10, short.loaded)
        assertFalse(short.more)
        assertEquals(GitController.COMMIT_PAGE, long.loaded, "one page at first")
        assertTrue(long.more)
        assertEquals(short.reads, long.reads)
        assertTrue(long.shown <= GitController.COMMIT_PAGE + 1, "one page of rows and the way to more: ${long.shown}")
    }

    private data class Work(val reads: Int, val loaded: Int, val more: Boolean, val shown: Int)

    private fun historyOf(commits: Int): Work {
        lateinit var work: Work
        runComposeUiTest {
            val dir = directory.resolve("history-$commits").apply { mkdirs() }.also { write(it, "10 mm") }
            val history = History(dir.path, commits)
            val program = Plans(local = history)
            program.openIn(dir)
            setContent { program.Screen() }
            waitForIdle()
            tab(GitTab.HISTORY).performClick()
            waitForIdle()
            val snapshot = checkNotNull(program.git.snapshot)
            val rows = snapshot.commits.count { onAllNodesWithTag("$GIT_COMMIT_ROW:${it.shortHash}").fetchSemanticsNodes().isNotEmpty() }
            work = Work(history.reads, snapshot.commits.size, snapshot.hasMoreCommits, rows + onAllNodesWithTag(GIT_LOAD_MORE).fetchSemanticsNodes().size)
        }
        return work
    }

    /** A repository at [root] of [count] commits one after another, which counts how often it is read. */
    private class History(private val root: String, count: Int) : GitBackend {
        var reads = 0
        private val commits = (0 until count).map { at ->
            val parent = if (at + 1 < count) listOf(name(at + 1)) else emptyList()
            GitCommit(name(at), name(at), parent, "Engineer", "2026-12-20T00:00:00Z", "Commit #$at")
        }

        private fun name(at: Int) = "a${at.toString().padStart(6, '0')}"

        override suspend fun findRepoRoot(directory: String) = root

        override suspend fun snapshot(repoRoot: String, projectDir: String, commitLimit: Int): GitRepoSnapshot {
            reads++
            return GitRepoSnapshot(
                repoRoot = repoRoot,
                projectSubdir = "",
                branch = "main",
                detachedHash = null,
                upstream = null,
                remoteUrl = null,
                ahead = 0,
                behind = 0,
                merging = false,
                changes = emptyList(),
                branches = listOf(GitBranch("main", isCurrent = true, isRemote = false)),
                tags = emptyList(),
                commits = commits.take(commitLimit),
                hasMoreCommits = commits.size > commitLimit,
            )
        }

        override suspend fun readFile(repoRoot: String, repoRelativePath: String, revision: String?): String? = null

        override suspend fun commitFiles(repoRoot: String, hash: String): List<GitCommitFile> = emptyList()

        override suspend fun run(repoRoot: String, op: GitOp): GitActionResult = GitActionResult.Ok()

        override fun watchRepo(repoRoot: String): Flow<Unit> = emptyFlow()
    }
}

/** What a row of a list is folded and unfolded by. */
private val fold = SemanticsMatcher("a row's fold arrow") { node ->
    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("Fold ") || it.startsWith("Unfold ") }
}
