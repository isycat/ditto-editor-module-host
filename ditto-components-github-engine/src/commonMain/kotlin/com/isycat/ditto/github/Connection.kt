package com.isycat.ditto.github

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import toolkit.files.Sha256

/** A repository the person gave the app access to on GitHub. */
@Serializable
data class Given(
    val id: Long,
    @SerialName("full_name") val name: String,
    @SerialName("default_branch") val branch: String = "",
    val private: Boolean = false,
)

/**
 * GitHub's pages opened for a person, in a window of the browser's own, and what they come back with. Each platform's:
 * a page's window beside it, or the system's browser and an address on this computer.
 */
interface GitHubPages {
    /**
     * Opens the page at the address [at] makes of the one GitHub is to return to, and of the app's page the endpoint is
     * to send the person on to, null where GitHub returns here by itself; waits until it does, with what came back.
     */
    suspend fun visit(signIn: SignIn, at: (back: String, page: String?) -> String): Returned

    /** Opens [address], where the person chooses what the app may reach; nothing tells when that is done. */
    fun open(address: String)

    /** Closes the window, once GitHub has answered or nobody waits for it. */
    fun done()
}

/** What the endpoint says of signing in: the GitHub App's number and name, where GitHub returns, and where a browser is left after. */
@Serializable
class SignIn(val client: String, val slug: String, val callback: String, val connected: String)

/** What GitHub returned to [back] with. */
class Returned(val back: String, val values: Map<String, String>)

/** Bytes nobody can guess. */
fun interface Randomness {
    fun bytes(count: Int): ByteArray
}

/** From the random source each system and browser has for secrets, which Kotlin makes its random UUIDs of. */
@OptIn(ExperimentalUuidApi::class)
object SystemRandomness : Randomness {
    override fun bytes(count: Int): ByteArray {
        // A UUID has 122 random bits: three, hashed, give a block all of whose 256 bits are.
        val blocks = generateSequence {
            sha256(Uuid.random().toByteArray() + Uuid.random().toByteArray() + Uuid.random().toByteArray())
        }
        return blocks.take((count + BLOCK - 1) / BLOCK).fold(ByteArray(0), ByteArray::plus).copyOf(count)
    }

    private const val BLOCK = 32
}

private fun sha256(bytes: ByteArray): ByteArray = Sha256().apply { update(bytes) }.digest()

/** Why the person is not connected. */
sealed class NotConnected(message: String) : Exception(message) {
    /** They said no on GitHub's page. */
    class Declined : NotConnected("declined on GitHub")

    /** What came back does not belong to what was asked, or is too old: connect again. */
    class Stale : NotConnected("the answer does not fit the question")

    /** The browser did not open GitHub's window. */
    class Blocked : NotConnected("the browser opened no window")

    /** They have to pass GitHub's page again: too long unused, or taken back there. */
    class SignedOut : NotConnected("signing in to GitHub has ended")

    /** GitHub gives access to no such repository, or would give more than that one. */
    class NoAccess : NotConnected("no access to this repository")

    /** The sign-in endpoint or GitHub did not answer as it should. */
    class Unavailable : NotConnected("signing in is not available")
}

/** Where a computer keeps that the person is signed in, for the next start. What is kept is worth access: no file is a place for it. */
interface SignedIn {
    suspend fun kept(): String?

    /** Keeps [value] in place of what was, null for nothing. */
    suspend fun keep(value: String?)
}

/** Keeps it for as long as the app runs. */
class SignedInMeanwhile : SignedIn {
    private var value: String? = null

    override suspend fun kept() = value

    override suspend fun keep(value: String?) {
        this.value = value
    }
}

/**
 * Access to GitHub through the sign-in endpoint at [endpoint], which ends in `/`: one token for each repository, held in
 * memory alone and asked for as it is needed. What keeps the person signed in is a pass only the endpoint can read, held
 * in [signedIn], or by the browser itself where the page is on the endpoint's own domain.
 */
class Connection(
    private val http: Http,
    private val endpoint: String,
    private val pages: GitHubPages,
    private val signedIn: SignedIn,
    private val randomness: Randomness = SystemRandomness,
    private val site: String = "https://github.com",
) {
    private class Token(val value: String, val until: TimeMark)

    private val tokens = mutableMapOf<Long, Token>()
    private val one = Mutex()
    private var known: SignIn? = null

    /** Whether the person passed GitHub since the app started: then it is not opened again to connect what they gave. */
    private var passed = false

    /** Until when the endpoint is not asked again whether the person is signed in, as it said they are not. */
    private var signedOut: TimeMark? = null

    /** The token that reaches the repository [number]; null while there is none. */
    fun token(number: Long): String? = tokens[number]?.value

    /**
     * A token that reaches the repository [number] and is not [refused], which GitHub no longer took. Fails with
     * [GitHubFailure.SignedOut] where the person has to pass GitHub first.
     */
    suspend fun access(number: Long, refused: String? = null): String = one.withLock {
        tokens[number]?.takeIf { it.value != refused && it.until.hasNotPassedNow() }?.let { return it.value }
        tokens -= number
        if (signedOut?.hasNotPassedNow() == true) throw GitHubFailure.SignedOut()
        openedAgain(number)
    }

    private suspend fun openedAgain(number: Long): String = try {
        opened(number, null)
    } catch (away: NotConnected.Unavailable) {
        throw GitHubFailure.Offline(away)
    } catch (none: NotConnected) {
        throw signedOut(number, none)
    }

    private suspend fun signedOut(number: Long, why: NotConnected): GitHubFailure {
        // No longer given on GitHub: it is let go of here too.
        if (why is NotConnected.NoAccess) leave(number)
        return GitHubFailure.SignedOut()
    }

    /** The repositories the person gave the app access to on GitHub, whose page they pass first unless they just did. */
    suspend fun repositories(): List<Given> = one.withLock {
        val body = if (passed) Asked() else Asked(code = passed())
        JSON.decodeFromString<Offered>(ask("repositories", body)).repositories
    }

    /** Gets access to the repository [number], which the person chose. */
    suspend fun connect(number: Long) = one.withLock {
        opened(number, null)
        Unit
    }

    /** Has the person pass GitHub, and gets access to the repository [number] again. */
    suspend fun signIn(number: Long) = one.withLock {
        opened(number, passed())
        Unit
    }

    /** Opens GitHub's page where the person chooses the repositories the app may reach. */
    suspend fun choose() = pages.open("$site/apps/${app().slug}/installations/new")

    /** Forgets the access to [number], and has GitHub end it. Whether GitHub was told; it is forgotten here either way. */
    suspend fun disconnect(number: Long): Boolean = one.withLock { leave(number) }

    /** Stops asking: the window closes. */
    fun cancel() = pages.done()

    /** Whether signing in is offered here: the endpoint answers as itself. */
    suspend fun offered(): Boolean = try {
        app()
        true
    } catch (_: GitHubFailure.Offline) {
        false
    } catch (_: NotConnected) {
        false
    } catch (_: IllegalArgumentException) {
        // A site without the endpoint may answer every address with its page.
        false
    }

    private suspend fun app(): SignIn = known ?: JSON.decodeFromString<SignIn>(sent("GET", "app", null)).also { known = it }

    private suspend fun opened(number: Long, code: Code?): String {
        val opened = JSON.decodeFromString<Opened>(ask("token", Asked(code, repository = number)))
        hold(held().let { it.copy(repositories = it.repositories + number, left = it.left - number) })
        tokens[number] = Token(opened.token, TimeSource.Monotonic.markNow() + opened.seconds.seconds - SPARE)
        return opened.token
    }

    /** Lets go of [number]; whether the endpoint and GitHub were told. */
    private suspend fun leave(number: Long): Boolean {
        val before = held()
        val left = before.repositories - number
        val body = Asked(pass = before.pass, repository = number, token = tokens.remove(number)?.value)
        // Gone here first, whatever answers. A pass that opens other repositories stays, and so does one the browser
        // holds: that this one is let go of is then told the next time.
        val owed = before.pass == null || left.isNotEmpty()
        hold(Held(before.pass.takeIf { left.isNotEmpty() }, left, if (owed) before.left + number else before.left))
        return try {
            val pass = JSON.decodeFromString<Left>(sent("POST", "leave", JSON.encodeToString(body))).pass
            hold(held().let { it.copy(pass = pass, left = it.left - number) })
            true
        } catch (_: GitHubFailure) {
            false
        } catch (_: NotConnected) {
            false
        }
    }

    /** Has the person pass GitHub, for what only they can give. */
    private suspend fun passed(): Code {
        val secret = secret()
        val verifier = secret()
        val challenge = URL_SAFE.encode(sha256(verifier.encodeToByteArray()))
        val app = app()
        var state = secret
        val returned = pages.visit(app) { back, page ->
            // The endpoint reads the page to go on to after the dot; what comes back is compared whole.
            state = secret + page?.let { "." + URL_SAFE.encode(it.encodeToByteArray()) }.orEmpty()
            val returns = asked(back)
            "$site/login/oauth/authorize?client_id=${app.client}&redirect_uri=$returns&state=$state" +
                "&code_challenge=$challenge&code_challenge_method=S256"
        }
        // What comes next is asked in the app, so the window doesn't stay in front of it.
        pages.done()
        val ours = returned.values.takeIf { it["state"] == state }.orEmpty()
        val code = ours["code"] ?: throw if (ours["error"] == "access_denied") NotConnected.Declined() else NotConnected.Stale()
        return Code(code, verifier, returned.back)
    }

    private fun secret() = URL_SAFE.encode(randomness.bytes(SECRET_BYTES))

    /** Asks the endpoint for [what] as the person signed in here, and holds the pass it hands on. */
    private suspend fun ask(what: String, body: Asked): String {
        held().left.forEach { if (it != body.repository) leave(it) }
        val answer = try {
            sent(what, body)
        } catch (_: NotSignedIn) {
            // Another window may have renewed the pass at the same moment: it holds the new one by then.
            if (body.code != null) throw NotConnected.Unavailable()
            delay(RENEWING)
            try {
                sent(what, body)
            } catch (_: NotSignedIn) {
                passed = false
                tokens.clear()
                hold(held().copy(pass = null))
                signedOut = TimeSource.Monotonic.markNow() + OUT
                throw NotConnected.SignedOut()
            }
        }
        signedOut = null
        if (body.code != null) passed = true
        return answer
    }

    private suspend fun sent(what: String, body: Asked): String {
        val answer = sent("POST", what, JSON.encodeToString(Asked(body.code, held().pass, body.repository)))
        hold(held().copy(pass = JSON.decodeFromString<Left>(answer).pass))
        return answer
    }

    private suspend fun sent(method: String, what: String, body: String?): String {
        val answer = try {
            http.send(method, endpoint + what, if (body == null) emptyMap() else mapOf("Content-Type" to "application/json"), body)
        } catch (away: Unreachable) {
            throw GitHubFailure.Offline(away)
        }
        if (answer.status in DONE) return answer.body
        val refused = runCatching { JSON.decodeFromString<Failure>(answer.body) }.getOrNull()
        refused?.pass?.let { pass -> hold(held().copy(pass = pass)) }
        throw when (refused?.reason) {
            "CODE" -> NotConnected.Stale()
            "REPOSITORY" -> NotConnected.NoAccess()
            "SIGN_IN" -> NotSignedIn()
            "SIGN_IN_FOR_THIS" -> {
                passed = false
                NotConnected.SignedOut()
            }
            else -> NotConnected.Unavailable()
        }
    }

    private suspend fun held(): Held = signedIn.kept()?.let { runCatching { JSON.decodeFromString<Held>(it) }.getOrNull() } ?: Held()

    private suspend fun hold(held: Held) {
        if (held != held()) signedIn.keep(if (held == Held()) null else JSON.encodeToString(held))
    }

    private class NotSignedIn : Exception()

    /** What is kept: the endpoint's [pass], the [repositories] connected with it, and those [left] while it couldn't be told. */
    @Serializable
    private data class Held(val pass: String? = null, val repositories: Set<Long> = emptySet(), val left: Set<Long> = emptySet())

    @Serializable
    private class Code(val code: String, val verifier: String, val redirect: String)

    @Serializable
    private class Asked(val code: Code? = null, val pass: String? = null, val repository: Long? = null, val token: String? = null)

    @Serializable
    private class Offered(val repositories: List<Given>)

    @Serializable
    private class Opened(val token: String, val seconds: Long)

    @Serializable
    private class Left(val pass: String? = null)

    @Serializable
    private class Failure(val reason: String, val pass: String? = null)

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
        val URL_SAFE = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
        val DONE = 200..299

        /** A token is asked for anew this long before it ends. */
        val SPARE = 1.minutes

        /** How long another window takes at most to hold the pass it renewed. */
        val RENEWING = 1.seconds

        /** How long the word that the person is signed out stands: another window may sign them in. */
        val OUT = 1.minutes

        /** The 256 bits RFC 7636 recommends for the secret half, 43 characters as text. */
        const val SECRET_BYTES = 32

        fun asked(address: String) = escaped(address).replace("/", "%2F")
    }
}
