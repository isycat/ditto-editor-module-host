package com.isycat.ditto.github

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Branches of a repository on the stand-in: made, gone to, merged and let go of, without git. */
class BranchesTest {
    private val gitHub = StandInGitHub()

    private suspend fun opened(vararg files: Pair<String, String>): Repository {
        gitHub.commit(mapOf(*files))
        return Repository(Link(1, "somebody/part", "main"), GitHubApi(gitHub, "somebody/part") { "token" }, InMemory()).apply { open() }
    }

    private suspend fun Repository.commit(vararg files: Pair<String, String?>) {
        write(mapOf(*files))
        change { it.stage(it.edited.keys) }
        commit("ours")
    }

    @Test
    fun a_new_branch_takes_the_edits_along_and_leaves_the_old_one_as_it_was() = runTest {
        val repository = opened("a" to "1")
        repository.write(mapOf("a" to "2"))
        repository.makeBranch("wide", at = null, switch = true)
        repository.change { it.stage(listOf("a")) }
        repository.commit("wider")
        assertEquals("2" to "1", gitHub.files("wide")["a"] to gitHub.files("main")["a"])
        repository.switchTo("main")
        assertEquals("1", repository.read("a"))
        assertFailsWith<GitHubFailure.NameTaken> { repository.makeBranch("wide", at = null, switch = false) }
    }

    @Test
    fun an_edit_of_a_file_that_differs_there_keeps_the_branch() = runTest {
        val repository = opened("a" to "1", "b" to "1")
        repository.makeBranch("wide", at = null, switch = false)
        gitHub.commit(mapOf("a" to "2"), "wide")
        repository.write(mapOf("b" to "mine"))
        repository.switchTo("wide")
        assertEquals(listOf("2", "mine"), listOf("a", "b").map { repository.read(it) })
        repository.write(mapOf("a" to "mine"))
        assertFailsWith<GitHubFailure.NotCommitted> { repository.switchTo("main") }
        assertEquals("wide" to "mine", repository.copy.link.branch to repository.read("a"))
    }

    @Test
    fun a_branch_ahead_is_merged_without_a_commit() = runTest {
        val repository = opened("a" to "1")
        repository.makeBranch("wide", at = null, switch = false)
        val theirs = gitHub.commit(mapOf("a" to "2"), "wide")
        repository.merge("wide")
        assertEquals(theirs, gitHub.branches["main"])
        assertEquals("2", repository.read("a"))
        gitHub.asked.clear()
        repository.merge("wide")
        assertTrue(gitHub.asked.none { it.startsWith("P") }, "a branch merged already changes nothing")
    }

    @Test
    fun changes_of_different_files_are_merged_at_once() = runTest {
        val repository = opened("a" to "1", "b" to "1", "c" to "1")
        repository.makeBranch("wide", at = null, switch = false)
        val theirs = gitHub.commit(mapOf("a" to "2", "c" to null), "wide")
        repository.commit("b" to "ours")
        val ours = gitHub.branches["main"]
        gitHub.asked.clear()
        repository.merge("wide")
        assertEquals(mapOf("a" to "2", "b" to "ours"), gitHub.files())
        assertEquals(listOf(ours, theirs), gitHub.parents())
        assertTrue(repository.copy.clean)
        assertTrue(gitHub.asked.none { "git/blobs" in it }, "what GitHub has is neither read nor sent")
    }

    @Test
    fun a_side_is_chosen_for_each_file_changed_on_both_and_the_commit_finishes_the_merge() = runTest {
        val repository = opened("a" to "1", "b" to "1", "c" to "1")
        repository.makeBranch("wide", at = null, switch = false)
        val theirs = gitHub.commit(mapOf("a" to "theirs", "b" to "theirs", "c" to "theirs"), "wide")
        repository.commit("a" to "ours", "b" to "ours")
        repository.merge("wide")
        assertEquals(setOf("a", "b"), repository.copy.conflicts.keys)
        assertEquals("ours", repository.read("a"), "ours stands until a side is chosen")
        assertFailsWith<GitHubFailure.NotCommitted> { repository.switchTo("wide") }
        repository.change { it.resolve("a", ours = true).resolve("b", ours = false).stage(listOf("a", "b")) }
        repository.commit("Merge")
        assertEquals(mapOf("a" to "ours", "b" to "theirs", "c" to "theirs"), gitHub.files())
        assertEquals(theirs, gitHub.parents().last())
        assertTrue(repository.copy.clean)
    }

    @Test
    fun a_merge_that_keeps_every_file_of_ours_is_still_a_merge() = runTest {
        val repository = opened("a" to "1")
        repository.makeBranch("wide", at = null, switch = false)
        gitHub.commit(mapOf("a" to "theirs"), "wide")
        repository.commit("a" to "ours")
        repository.merge("wide")
        repository.change { it.resolve("a", ours = true) }
        repository.commit("Merge")
        assertEquals("ours" to 2, gitHub.files()["a"] to gitHub.parents().size)
    }

    @Test
    fun a_merge_abandoned_leaves_the_branch_as_it_was() = runTest {
        val repository = opened("a" to "1", "b" to "1")
        repository.makeBranch("wide", at = null, switch = false)
        gitHub.commit(mapOf("a" to "theirs", "b" to "theirs"), "wide")
        repository.commit("a" to "ours")
        repository.merge("wide")
        repository.change(WorkingCopy::undone)
        assertEquals(listOf("ours", "1"), listOf("a", "b").map { repository.read(it) })
        assertTrue(repository.copy.clean)
    }

    @Test
    fun a_merge_goes_on_where_the_branch_moved_meanwhile() = runTest {
        val repository = opened("a" to "1", "b" to "1", "c" to "1")
        repository.makeBranch("wide", at = null, switch = false)
        gitHub.commit(mapOf("a" to "theirs", "b" to "theirs"), "wide")
        repository.commit("a" to "ours")
        repository.merge("wide")
        repository.change { it.resolve("a", ours = false).stage(listOf("a")) }
        gitHub.commit(mapOf("c" to "newer"))
        assertFailsWith<GitHubFailure.Moved> { repository.commit("Merge") }
        repository.update()
        repository.commit("Merge")
        assertEquals(mapOf("a" to "theirs", "b" to "theirs", "c" to "newer"), gitHub.files())
        assertEquals(2, gitHub.parents().size)
    }

    @Test
    fun a_commit_is_taken_back_with_a_side_to_choose_where_the_file_changed_since() = runTest {
        val repository = opened("a" to "1", "b" to "1")
        repository.commit("a" to "2", "b" to null)
        val undone = checkNotNull(repository.copy.base)
        repository.revert(undone)
        assertEquals(mapOf("a" to "1", "b" to "1"), gitHub.files())
        repository.commit("a" to "2")
        val changed = checkNotNull(repository.copy.base)
        repository.commit("a" to "3")
        repository.revert(changed)
        assertEquals(setOf("a"), repository.copy.conflicts.keys)
        assertEquals("3", gitHub.files()["a"])
        assertEquals(changed, repository.copy.reverting)
        repository.change { it.resolve("a", ours = false).stage(listOf("a")) }
        assertFailsWith<GitHubFailure.NotCommitted> { repository.makeBranch("wide", at = null, switch = true) }
        assertEquals(setOf("main"), gitHub.branches.keys, "no branch is left behind")
        repository.commit("Revert")
        assertEquals("1", gitHub.files()["a"])
        assertTrue(repository.copy.clean)
    }

    @Test
    fun a_merge_that_changes_workflows_says_so_and_changes_nothing() = runTest {
        val repository = opened("a" to "1")
        repository.makeBranch("wide", at = null, switch = false)
        gitHub.commit(mapOf(".github/workflows/build.yml" to "on: push"), "wide")
        assertFailsWith<GitHubFailure.Workflows> { repository.merge("wide") }
        repository.commit("a" to "2")
        assertFailsWith<GitHubFailure.Workflows> { repository.merge("wide") }
        assertTrue(repository.copy.clean)
    }

    @Test
    fun a_branch_with_commits_of_its_own_is_deleted_only_by_force() = runTest {
        val repository = opened("a" to "1")
        repository.makeBranch("wide", at = null, switch = false)
        gitHub.commit(mapOf("a" to "2"), "wide")
        assertFailsWith<GitHubFailure.NotMerged> { repository.deleteBranch("wide", force = false) }
        repository.deleteBranch("wide", force = true)
        assertEquals(listOf("main"), repository.branches().map(Named::name))
    }

    @Test
    fun a_branch_renamed_is_still_the_one_worked_on() = runTest {
        val repository = opened("a" to "1")
        repository.renameBranch("main", "trunk")
        repository.commit("a" to "2")
        assertEquals("2", gitHub.files("trunk")["a"])
    }

    @Test
    fun a_branch_starts_at_a_tag() = runTest {
        val repository = opened("a" to "1")
        repository.makeTag("v1", at = null)
        repository.commit("a" to "2")
        repository.makeBranch("fix", at = "v1", switch = true)
        assertEquals("1", repository.read("a"))
        assertEquals(listOf("v1"), repository.tags().map(Named::name))
        repository.deleteTag("v1")
        assertTrue(repository.tags().isEmpty())
    }
}
