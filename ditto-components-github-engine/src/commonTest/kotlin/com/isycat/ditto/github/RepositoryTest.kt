package com.isycat.ditto.github

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A project opened, saved and committed in a repository on the stand-in, with what others commit meanwhile. */
class RepositoryTest {
    private val gitHub = StandInGitHub()
    private val kept = InMemory()

    private fun repository() = Repository(Link(1, "somebody/part", "main"), GitHubApi(gitHub, "somebody/part") { "token" }, kept)

    private suspend fun opened() = repository().apply { open() }

    @Test
    fun saves_stay_here_until_they_are_committed() = runTest {
        gitHub.commit(mapOf("a" to "1", "b" to "1"))
        val repository = opened()
        repository.write(mapOf("a" to "2", "c" to "new", "b" to null))
        assertEquals("1", gitHub.files()["a"])
        repository.change { it.stage(it.edited.keys) }
        repository.commit("Widen the plate")
        assertEquals(mapOf("a" to "2", "c" to "new"), gitHub.files())
        assertEquals("Widen the plate", gitHub.message())
        assertTrue(repository.copy.clean)
    }

    @Test
    fun a_file_saved_as_it_was_is_no_change() = runTest {
        gitHub.commit(mapOf("a" to "1"))
        val repository = opened()
        repository.write(mapOf("a" to "2"))
        repository.write(mapOf("a" to "1"))
        assertTrue(repository.copy.clean)
    }

    @Test
    fun what_is_staged_is_committed_as_it_was_staged() = runTest {
        gitHub.commit(mapOf("a" to "1"))
        val repository = opened()
        repository.write(mapOf("a" to "2"))
        repository.change { it.stage(listOf("a")) }
        repository.write(mapOf("a" to "3"))
        repository.commit("Two")
        assertEquals("2", gitHub.files()["a"])
        assertEquals("3", repository.read("a"))
    }

    @Test
    fun edits_outlive_the_session_and_need_no_network() = runTest {
        gitHub.commit(mapOf("a" to "1"))
        opened().run {
            read("a")
            write(mapOf("a" to "2"))
        }
        gitHub.away = true
        val again = opened()
        assertEquals("2", again.read("a"))
        assertEquals("1", again.committed("a"))
        again.change { it.stage(listOf("a")) }
        assertFailsWith<GitHubFailure.Offline> { again.commit("Away") }
        gitHub.away = false
        again.commit("Back")
        assertEquals("2", gitHub.files()["a"])
    }

    @Test
    fun a_commit_never_overwrites_a_newer_one() = runTest {
        gitHub.commit(mapOf("a" to "1", "b" to "1"))
        val repository = opened()
        repository.write(mapOf("a" to "2"))
        repository.change { it.stage(listOf("a")) }
        gitHub.commit(mapOf("b" to "theirs"))
        assertFailsWith<GitHubFailure.Moved> { repository.commit("Mine") }
        assertEquals("1", gitHub.files()["a"])
        repository.update()
        assertEquals("theirs", repository.read("b"))
        repository.change { it.stage(listOf("a")) }
        repository.commit("Mine")
        assertEquals(mapOf("a" to "2", "b" to "theirs"), gitHub.files())
    }

    @Test
    fun a_file_changed_on_both_sides_waits_for_a_choice() = runTest {
        gitHub.commit(mapOf("a" to "1", "b" to "1"))
        val repository = opened()
        repository.write(mapOf("a" to "mine", "b" to "mine"))
        gitHub.commit(mapOf("a" to "theirs", "b" to null))
        repository.update()
        assertEquals(mapOf("a" to Edit(blobOf("theirs".encodeToByteArray())), "b" to Edit(null)), repository.copy.conflicts)
        assertEquals("mine", repository.read("a"))
        repository.change { it.resolve("a", ours = true).resolve("b", ours = false) }
        assertNull(repository.read("b"))
        repository.change { it.stage(listOf("a")) }
        repository.commit("Mine")
        assertEquals(mapOf("a" to "mine"), gitHub.files())
    }

    @Test
    fun the_same_change_on_both_sides_is_no_conflict() = runTest {
        gitHub.commit(mapOf("a" to "1"))
        val repository = opened()
        repository.write(mapOf("a" to "2"))
        gitHub.commit(mapOf("a" to "2"))
        repository.update()
        assertTrue(repository.copy.clean && repository.copy.conflicts.isEmpty())
    }

    @Test
    fun an_empty_repository_takes_its_first_commit() = runTest {
        val repository = opened()
        repository.write(mapOf("a" to "1", "b" to "2"))
        repository.change { it.stage(it.edited.keys) }
        repository.commit("Start")
        assertEquals(mapOf("a" to "1", "b" to "2"), gitHub.files())
    }

    @Test
    fun ended_access_says_so_and_loses_nothing() = runTest {
        gitHub.commit(mapOf("a" to "1"))
        val repository = opened()
        repository.write(mapOf("a" to "2"))
        repository.change { it.stage(listOf("a")) }
        gitHub.signedIn = false
        assertFailsWith<GitHubFailure.SignedOut> { repository.commit("Late") }
        assertEquals("2", repository.read("a"))
    }

    @Test
    fun a_file_that_is_no_text_goes_there_and_comes_back_as_it_was() = runTest {
        gitHub.commit(mapOf("a" to "1"))
        val mesh = ByteArray(3000) { (it * 7).toByte() }
        val repository = opened()
        repository.writeContents(mapOf("part.stl" to mesh, "a" to "2".encodeToByteArray()))
        repository.change { it.stage(it.edited.keys) }
        repository.commit("A mesh")
        assertContentEquals(mesh, gitHub.content("part.stl"))
        assertEquals(1, gitHub.asked.count { it == "POST git/blobs" }, "a text goes with the commit itself")
        kept.forget()
        assertContentEquals(mesh, opened().content("part.stl"))
        // Saved again as it is, it is no change, and nothing is sent or read for it.
        val asked = gitHub.asked.size
        opened().run {
            writeContents(mapOf("part.stl" to mesh))
            assertTrue(copy.clean)
        }
        assertEquals(asked, gitHub.asked.size)
    }

    @Test
    fun only_what_the_copy_still_names_is_kept() = runTest {
        gitHub.commit(mapOf("a" to "1"))
        val repository = opened()
        repository.read("a")
        repeat(5) { repository.write(mapOf("a" to "edit $it")) }
        assertEquals(setOf("1", "edit 4"), kept.contents.values.map { it.decodeToString() }.toSet())
        repository.change { it.stage(listOf("a")) }
        repository.commit("Edited")
        assertEquals(setOf("edit 4"), kept.contents.values.map { it.decodeToString() }.toSet())
    }

    @Test
    fun a_content_has_the_name_git_gives_it() {
        assertEquals("e69de29bb2d1d6434b8b29ae775ad8c2e48c5391", blobOf(ByteArray(0)))
        assertEquals("ce013625030ba8dba906f756967f9e9ca394464a", blobOf("hello\n".encodeToByteArray()))
        // Lengths round the end of a block, against `git hash-object`.
        BLOBS_OF_A.forEach { (length, blob) -> assertEquals(blob, blobOf(ByteArray(length) { 'a'.code.toByte() }), "$length") }
    }

    @Test
    fun a_file_read_once_is_not_asked_for_again() = runTest {
        gitHub.commit(mapOf("a" to "1"))
        opened().read("a")
        opened().read("a")
        assertEquals(1, gitHub.asked.count { "git/blobs" in it })
    }

    private companion object {
        val BLOBS_OF_A = mapOf(
            47 to "5e3bf7e629b4908cce461530c17a64365cb47303",
            48 to "12d42395b020f44bb7710113b31f688d0ebeda7c",
            54 to "60704cd2c753c0419b5d235cbf244ec4c696cded",
            55 to "d1985ddc2983785702b9a90effd5aff2f7cfdca4",
            56 to "1f973e890f52da1f22fa7e5620a628bc4ee74cb3",
            63 to "487e57f9763ebddbed2027c4452510c0ae0f95ff",
            64 to "71b7a71962774fa5c721e1163f935cb61a0e09e6",
            1000 to "a50be72b20f0e3f078d252e8e56b11b4bec67509",
        )
    }
}
