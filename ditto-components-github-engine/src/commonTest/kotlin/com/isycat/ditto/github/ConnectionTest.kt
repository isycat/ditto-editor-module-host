package com.isycat.ditto.github

import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Signing in with GitHub's pages and the endpoint stood in for. */
class ConnectionTest {
    private val sent = mutableListOf<Pair<String, String?>>()
    private var answer = Answer(200, """{"token":"one","seconds":28800,"pass":"sealed"}""")
    private var away = false
    private var after: Answer? = null
    private val http = Http { _, url, _, body ->
        if (away) throw Unreachable()
        sent += url to body
        if (url.endsWith("/app")) {
            Answer(200, """{"client":"client","slug":"app","callback":"$BACK","connected":"https://sign.example/app/connected"}""")
        } else {
            answer.also { after?.let { next -> answer = next } }
        }
    }

    /** GitHub's page as a person passes it: what it returns with, by what it was opened with. */
    private var returns: (Map<String, String>) -> Map<String, String> = { mapOf("code" to "good", "state" to it.getValue("state")) }
    private val visited = mutableListOf<String>()
    private val pages = object : GitHubPages {
        override suspend fun visit(signIn: SignIn, at: (String, String?) -> String): Returned {
            val address = at(signIn.callback, "https://one.example/app/github-return.html").also(visited::add)
            return Returned(
                signIn.callback,
                returns(address.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=') }),
            )
        }

        override fun open(address: String) {
            visited += address
        }

        override fun done() = Unit
    }
    private var next = 0
    private val randomness = Randomness { count -> ByteArray(count) { (next++).toByte() } }
    private val signedIn = SignedInMeanwhile()
    private val connection = Connection(http, "https://sign.example/app/", pages, signedIn, randomness)

    @Test
    fun access_is_to_one_repository_and_the_secret_half_never_reaches_the_page() = runTest {
        connection.signIn(7)
        assertEquals("one", connection.token(7))
        assertNull(connection.token(8))
        val asked = checkNotNull(sent.last().second)
        assertContains(asked, "\"repository\":7")
        val half = asked.substringAfter("\"verifier\":\"").substringBefore('"')
        assertEquals(43, half.length)
        assertFalse(half in visited.single())
        assertContains(visited.single(), "redirect_uri=https%3A%2F%2Fsign.example%2Fapp%2Fcallback")
        val page = visited.single().substringAfter("state=").substringBefore('&').substringAfter('.')
        assertEquals(
            "https://one.example/app/github-return.html",
            Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).decode(page).decodeToString(),
        )
    }

    @Test
    fun an_answer_to_another_question_is_not_taken() = runTest {
        returns = { mapOf("code" to "good", "state" to "another") }
        assertFailsWith<NotConnected.Stale> { connection.signIn(7) }
        assertFalse(sent.any { it.first.endsWith("token") })
    }

    @Test
    fun saying_no_on_GitHub_is_said_as_such() = runTest {
        returns = { mapOf("error" to "access_denied", "state" to it.getValue("state")) }
        assertFailsWith<NotConnected.Declined> { connection.signIn(7) }
    }

    @Test
    fun a_repository_without_access_is_said_as_such() = runTest {
        answer = Answer(403, """{"reason":"REPOSITORY"}""")
        assertFailsWith<NotConnected.NoAccess> { connection.signIn(7) }
        assertNull(connection.token(7))
    }

    @Test
    fun the_next_start_gets_access_without_GitHubs_page() = runTest {
        connection.signIn(7)
        val next = Connection(http, "https://sign.example/app/", pages, signedIn, randomness)
        assertEquals("one", next.access(7))
        assertContains(checkNotNull(sent.last().second), "\"pass\":\"sealed\"")
        assertEquals(1, visited.size)
        val asked = sent.size
        assertEquals("one", next.access(7))
        assertEquals(asked, sent.size, "a token that lasts is not asked for again")
        next.access(7, refused = "one")
        assertEquals(asked + 1, sent.size)
    }

    @Test
    fun access_another_window_renewed_meanwhile_is_taken_on_the_second_try() = runTest {
        connection.signIn(7)
        val taken = answer
        answer = Answer(403, """{"reason":"SIGN_IN"}""")
        after = taken
        assertEquals("one", connection.access(7, refused = "one"))
        assertEquals(1, visited.size)
    }

    @Test
    fun access_taken_back_on_GitHub_is_forgotten_after_one_more_try() = runTest {
        connection.signIn(7)
        answer = Answer(403, """{"reason":"SIGN_IN"}""")
        val asked = sent.size
        assertFailsWith<GitHubFailure.SignedOut> { connection.access(7, refused = "one") }
        assertFailsWith<GitHubFailure.SignedOut> { connection.access(7) }
        assertEquals(asked + 2, sent.size, "what the panel reads next does not ask again")
        assertFalse("sealed" in signedIn.kept().orEmpty())
        assertNull(connection.token(7))
    }

    @Test
    fun a_repository_no_longer_given_is_let_go_of() = runTest {
        connection.signIn(7)
        answer = Answer(403, """{"reason":"REPOSITORY"}""")
        assertFailsWith<GitHubFailure.SignedOut> { connection.access(7, refused = "one") }
        assertEquals("https://sign.example/app/leave", sent.last().first)
        assertNull(connection.token(7))
    }

    @Test
    fun disconnecting_offline_forgets_here_and_says_so_and_tells_the_endpoint_later_where_others_stay() = runTest {
        connection.signIn(7)
        connection.connect(8)
        away = true
        assertFalse(connection.disconnect(7))
        assertNull(connection.token(7))
        away = false
        connection.connect(8)
        assertContains(sent[sent.size - 2].first, "leave")
        assertContains(checkNotNull(sent[sent.size - 2].second), "\"repository\":7")
        away = true
        assertFalse(connection.disconnect(8))
        assertNull(signedIn.kept(), "with the last repository nothing is kept")
    }

    @Test
    fun without_an_answer_who_is_signed_in_stays_so() = runTest {
        connection.signIn(7)
        away = true
        assertFailsWith<GitHubFailure.Offline> { connection.access(7, refused = "one") }
        away = false
        assertEquals("one", connection.access(7))
    }

    private companion object {
        const val BACK = "https://sign.example/app/callback"
    }
}
