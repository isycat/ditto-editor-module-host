package com.isycat.ditto.github

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.files.shown
import toolkit.shell.ChildProcess
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** [LocalGit] with the system's own git, in repositories among the temporary files. */
class LocalGitTest {
    private val backend = LocalGit()
    private val tempRoot = Disk.temporaryDirectory("local-git")

    @AfterTest
    fun cleanUp() {
        // git's objects are read-only, which Windows deletes for git alone.
        git(tempRoot, "init")
        git(tempRoot, "clean", "-ffdxq")
        deleteWhole(tempRoot)
    }

    private fun git(dir: FilePath, vararg args: String): String {
        val process = checkNotNull(ChildProcess.start(listOf("git") + args, dir, mapOf("GIT_TERMINAL_PROMPT" to "0")))
        process.closeInput()
        val output = StringBuilder()
        val buffer = ByteArray(4096)
        while (true) {
            val count = process.read(buffer)
            if (count < 0) break
            output.append(buffer.decodeToString(0, count))
        }
        assertEquals(0, process.waitFor(), "git ${args.joinToString(" ")} failed: $output")
        process.close()
        return output.toString().trim()
    }

    private fun initRepo(dir: FilePath) {
        Disk.makeDirectories(dir)
        git(dir, "init", "-b", "main")
        git(dir, "config", "user.name", "Test")
        git(dir, "config", "user.email", "test@example.com")
        // A system that ends lines its own way would change what is read back.
        git(dir, "config", "core.autocrlf", "false")
    }

    private fun write(dir: FilePath, size: String) = Disk.write(dir.resolve(FILE), "size: $size\n".encodeToByteArray())

    @Test
    fun whatIsNotTrackedIsDiscardedWithARepositoryInIt() = runTest(timeout = LONGEST) {
        val work = tempRoot.resolve("outer").also(::initRepo)
        write(work, "1")
        git(work, "add", "-A")
        git(work, "commit", "-m", "First")
        val inner = work.resolve("inner").also(::initRepo)
        write(inner, "2")
        git(inner, "add", "-A")
        git(inner, "commit", "-m", "Inner")
        Disk.write(work.resolve("notes [a].txt"), "new".encodeToByteArray())
        Disk.write(work.resolve("notes a.txt"), "stays".encodeToByteArray())
        val changes = backend.snapshot(work.shown, work.shown, 1).changes.map { it.path }.sorted()
        assertEquals(listOf("inner/", "notes [a].txt", "notes a.txt"), changes)
        assertIs<GitActionResult.Ok>(backend.run(work.shown, GitOp.Discard(emptyList(), changes - "notes a.txt")))
        assertNull(Disk.kind(inner))
        assertEquals(listOf("notes a.txt"), backend.snapshot(work.shown, work.shown, 1).changes.map { it.path })
    }

    @Test
    fun aDirectoryIsSetUpOnceAndFoundFromWithin() = runTest(timeout = LONGEST) {
        val project = tempRoot.resolve("project").also(Disk::makeDirectories)
        assertNull(backend.findRepoRoot(project.shown))
        assertNull(backend.findRepoRoot(tempRoot.resolve("nowhere").shown))

        Disk.write(project.resolve(".gitignore"), "build".encodeToByteArray())
        repeat(2) { backend.setUp(project, ProjectGitSetup(), listOf("*.writing")) }
        assertEquals("build\n*.writing\n", Disk.read(project.resolve(".gitignore")).decodeToString())
        assertEquals(project.shown, backend.findRepoRoot(project.shown))

        val first = "https://github.com/octo/plans.git"
        backend.setUp(project, ProjectGitSetup(first))
        assertEquals(first, git(project, "remote", "get-url", "origin"))
        backend.setUp(project, ProjectGitSetup("https://github.com/octo/other.git"))
        assertEquals("https://github.com/octo/other.git", git(project, "remote", "get-url", "origin"))

        val within = project.resolve("parts/brücke").also(Disk::makeDirectories)
        backend.setUp(within, ProjectGitSetup())
        assertNull(Disk.kind(within.resolve(".git")), "no repository within a repository")
        assertEquals(project.shown, backend.findRepoRoot(within.shown))
        assertEquals("parts/brücke/", backend.snapshot(project.shown, within.shown, 1).projectSubdir)
        val ignored = project.resolve("build").also(Disk::makeDirectories)
        assertNull(backend.findRepoRoot(ignored.shown), "what a repository ignores is in none")
    }

    @Test
    fun aComputerWithoutGitIsSaid() = runTest(timeout = LONGEST) {
        val none = LocalGit("no-such-git-program")
        assertNull(none.findRepoRoot(tempRoot.shown))
        assertTrue(assertFailsWith<GitSetUpFailed> { none.setUp(tempRoot, ProjectGitSetup()) }.reason.isNotBlank())
    }

    @Test
    fun stagesUnstagesCommitsDiffsAndDiscardsChanges() = runTest(timeout = LONGEST) {
        val repo = tempRoot.resolve("work")
        initRepo(repo)
        write(repo, "10 mm")

        val initial = backend.snapshot(repo.shown, repo.shown, commitLimit = 20)
        assertTrue(initial.changes.any { it.path == FILE && it.kind == ChangeKind.UNTRACKED })
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Stage(listOf(FILE))))
        val stagedUnborn = backend.snapshot(repo.shown, repo.shown, commitLimit = 20)
        assertTrue(stagedUnborn.changes.any { it.path == FILE && it.staged })
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Unstage(listOf(FILE))))
        val unstagedUnborn = backend.snapshot(repo.shown, repo.shown, commitLimit = 20)
        assertTrue(unstagedUnborn.changes.none { it.staged })

        val allPaths = unstagedUnborn.changes.map { it.path }.distinct()
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Stage(allPaths)))
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Commit("Initial")))

        val afterCommit = backend.snapshot(repo.shown, repo.shown, commitLimit = 20)
        assertEquals("main", afterCommit.branch)
        assertTrue(afterCommit.changes.isEmpty())
        assertEquals(1, afterCommit.commits.size)
        assertEquals("Initial", afterCommit.commits.single().subject)
        val firstHash = afterCommit.commits.single().hash
        val firstFiles = backend.commitFiles(repo.shown, firstHash)
        assertTrue(firstFiles.any { it.path == FILE && it.kind == ChangeKind.ADDED })

        val outside = repo.sibling("outside.txt").also { Disk.write(it, "stays".encodeToByteArray()) }
        write(repo, "18 mm")
        val modified = backend.snapshot(repo.shown, repo.shown, commitLimit = 20)
        val headText = backend.readFile(repo.shown, FILE, "HEAD")
        val diskText = backend.readFile(repo.shown, FILE, null)
        assertEquals("size: 10 mm\n" to "size: 18 mm\n", headText to diskText)

        Disk.write(repo.resolve("scratch.txt"), "temp".encodeToByteArray())
        Disk.write(repo.resolve("scratch/deep/one.txt"), "temp".encodeToByteArray())
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Discard(listOf(FILE), listOf("scratch.txt", "scratch", "../outside.txt"))))
        val clean = backend.snapshot(repo.shown, repo.shown, commitLimit = 20)
        assertTrue(clean.changes.isEmpty())
        assertNull(Disk.kind(repo.resolve("scratch.txt")))
        assertNull(Disk.kind(repo.resolve("scratch")))
        assertNotNull(Disk.kind(outside), "nothing outside the repository is discarded")
    }

    @Test
    fun supportsBranchesTagsMergesConflictsAndRevert() = runTest(timeout = LONGEST) {
        val repo = tempRoot.resolve("branches")
        initRepo(repo)
        write(repo, "10 mm")
        val firstPaths = backend.snapshot(repo.shown, repo.shown, 20).changes.map { it.path }
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Stage(firstPaths)))
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Commit("Base 10 mm")))

        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.CreateBranch("thick", startPoint = null, checkout = true)))
        write(repo, "20 mm")
        val thickPaths = backend.snapshot(repo.shown, repo.shown, 20).changes.map { it.path }
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Stage(thickPaths)))
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Commit("Thick 20 mm")))

        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.CreateTag("v1.0")))
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.RenameBranch("thick", "thicker")))
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.SwitchBranch("main")))

        write(repo, "15 mm")
        val mainPaths = backend.snapshot(repo.shown, repo.shown, 20).changes.map { it.path }
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Stage(mainPaths)))
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Commit("Main 15 mm")))

        val mergeFail = backend.run(repo.shown, GitOp.MergeBranch("thicker"))
        assertIs<GitActionResult.Failed>(mergeFail)
        val conflicted = backend.snapshot(repo.shown, repo.shown, 20)
        assertTrue(conflicted.merging)
        val conflictFile = conflicted.changes.first { it.kind == ChangeKind.CONFLICTED }
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.AbortMerge))
        assertFalse(backend.snapshot(repo.shown, repo.shown, 20).merging)

        assertIs<GitActionResult.Failed>(backend.run(repo.shown, GitOp.MergeBranch("thicker")))
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.ResolveConflict(conflictFile.path, ConflictResolution.THEIRS)))
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Commit("Resolve conflict keeping theirs")))

        val merged = backend.snapshot(repo.shown, repo.shown, 20)
        assertFalse(merged.merging)
        assertTrue(merged.tags.any { it.name == "v1.0" })
        assertTrue(merged.branches.any { it.name == "thicker" })
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.DeleteBranch("thicker")))
        assertFalse(backend.snapshot(repo.shown, repo.shown, 20).branches.any { it.name == "thicker" })

        write(repo, "25 mm")
        val revPaths = backend.snapshot(repo.shown, repo.shown, 20).changes.map { it.path }
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Stage(revPaths)))
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Commit("Jump to 25 mm")))
        val topHash = backend.snapshot(repo.shown, repo.shown, 20).commits.first().hash
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.RevertCommit(topHash)))
        val revertedText = backend.readFile(repo.shown, conflictFile.path, null)
        assertNotNull(revertedText)
        assertTrue("20 mm" in revertedText, "reverted back to 20 mm: $revertedText")

        assertIs<GitActionResult.Failed>(backend.run(repo.shown, GitOp.RevertCommit(merged.commits.first().hash + "^")))
        assertTrue(backend.snapshot(repo.shown, repo.shown, 20).reverting)
        val before = backend.readFile(repo.shown, conflictFile.path, THEIRS_REVERTED)
        assertTrue("10 mm" in before.orEmpty(), "the side of a revert is the file before the commit taken back: $before")
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.AbortRevert))
        assertFalse(backend.snapshot(repo.shown, repo.shown, 20).reverting)
    }

    @Test
    fun supportsRemotePushFetchPullAndPagedHistory() = runTest(timeout = LONGEST) {
        val bare = tempRoot.resolve("origin.git").also(Disk::makeDirectories)
        git(bare, "init", "--bare")

        val local = tempRoot.resolve("local")
        initRepo(local)
        assertIs<GitActionResult.Ok>(backend.run(local.shown, GitOp.SetRemote(bare.text)))
        repeat(5) { idx ->
            write(local, "${10 + idx} mm")
            val paths = backend.snapshot(local.shown, local.shown, 10).changes.map { it.path }
            assertIs<GitActionResult.Ok>(backend.run(local.shown, GitOp.Stage(paths)))
            assertIs<GitActionResult.Ok>(backend.run(local.shown, GitOp.Commit("Rev ${idx + 1}")))
        }
        val paged = backend.snapshot(local.shown, local.shown, commitLimit = 2)
        assertEquals(2, paged.commits.size)
        assertTrue(paged.hasMoreCommits)

        assertIs<GitActionResult.Ok>(backend.run(local.shown, GitOp.Push))
        assertIs<GitActionResult.Ok>(backend.run(local.shown, GitOp.Fetch))
        val synced = backend.snapshot(local.shown, local.shown, commitLimit = 10)
        assertEquals(0, synced.ahead)
        assertEquals(0, synced.behind)
        assertTrue(synced.branches.any { it.isRemote && it.name == "origin/main" })
        assertIs<GitActionResult.Ok>(backend.run(local.shown, GitOp.Pull))
    }

    @Test
    fun watchesGitDirectoryAndEmitsSettledSignalOnCommit() = runTest(timeout = LONGEST) {
        val repo = tempRoot.resolve("watched")
        initRepo(repo)
        write(repo, "10 mm")
        val initial = backend.snapshot(repo.shown, repo.shown, 10).changes.map { it.path }
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Stage(initial)))
        assertIs<GitActionResult.Ok>(backend.run(repo.shown, GitOp.Commit("First")))

        val ready = CompletableDeferred<Unit>()
        val trigger = launch(Dispatchers.IO) {
            ready.await()
            write(repo, "12 mm")
            git(repo, "add", "-A")
            git(repo, "commit", "-m", "External commit")
        }
        backend.watchRepo(repo.shown) { ready.complete(Unit) }.first()
        trigger.join()
    }

    private companion object {
        const val FILE = "größe.txt"

        /** A machine with much else to do starts a program slowly. */
        val LONGEST = 3.minutes
    }
}
