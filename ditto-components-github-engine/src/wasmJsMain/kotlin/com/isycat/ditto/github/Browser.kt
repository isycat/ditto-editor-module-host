@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto.github

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlin.js.Promise

/**
 * GitHub in a page, signed in to through [signIn]. [named] is what this app's database, its entry in the page's storage and
 * the channel [returnPage] answers on are called: another app on the same domain has another, and one renamed has lost
 * what was kept.
 */
fun browserGitHub(signIn: String, named: String, returnPage: String = "github-return.html"): GitHub {
    val http = BrowserHttp(signIn)
    return GitHub(http, Connection(http, signIn, BrowserPages(named, returnPage), SignedInBrowser(named))) { KeptInBrowser(named, it) }
}

/**
 * The page's requests, through the browser's fetch. Those to the sign-in [endpoint] alone take its cookie along, which
 * the page itself never sees.
 */
class BrowserHttp(private val endpoint: String) : Http {
    override suspend fun send(method: String, url: String, headers: Map<String, String>, body: String?): Answer {
        val answer: Fetched = try {
            fetched(method, url, Json.encodeToString(headers), body, url.startsWith(endpoint)).await()
        } catch (away: JsException) {
            throw Unreachable(away)
        }
        return Answer(answer.status, answer.body)
    }
}

private external interface Fetched : JsAny {
    val status: Int
    val body: String
}

@JsFun(
    """(method, url, headers, body, itself) => fetch(url, {
        method, headers: JSON.parse(headers), body: body ?? undefined, credentials: itself ? 'include' : 'omit', cache: 'no-store', referrerPolicy: 'no-referrer',
    }).then(async (answer) => ({ status: answer.status, body: await answer.text() }))""",
)
private external fun fetched(method: String, url: String, headers: String, body: String?, itself: Boolean): Promise<Fetched>

/**
 * GitHub's pages in a window beside the page, so the page and what is open in it stay. The endpoint sends the window
 * back to [returnPage], beside the page on its own domain, which tells the page GitHub's answer as JSON on the
 * [channel] no other domain hears, and closes when `close` comes back on it.
 */
class BrowserPages(private val channel: String, private val returnPage: String = "github-return.html") : GitHubPages {
    private var window: JsAny? = null

    override suspend fun visit(signIn: SignIn, at: (back: String, page: String?) -> String): Returned {
        val returned = CompletableDeferred<String>()
        go(at(signIn.callback, besidePage(returnPage))) { returned.complete(it) }
        return Returned(signIn.callback, Json.decodeFromString(returned.await()))
    }

    override fun open(address: String) = go(address) {}

    override fun done() {
        window?.let(::close)
        window = null
    }

    /** Opens the window at [address], in place of one still open; [on] takes what comes back. */
    private fun go(address: String, on: (String) -> Unit) {
        done()
        window = opened(address, channel, on) ?: throw NotConnected.Blocked()
    }
}

/** The address of [path] beside the page, whatever domain and folder it is served from. */
fun besidePage(path: String): String = resolved(path)

@JsFun("(path) => new URL(path, document.baseURI.split(/[?#]/)[0]).href")
private external fun resolved(path: String): String

// GitHub's pages may cut the window off from this page, so whether it is closed can't be seen, and it is asked to close
// on the channel too.
@JsFun(
    """(address, name, on) => {
        const window = globalThis.open(address, name, 'popup,width=960,height=780');
        if (!window) return null;
        const channel = new BroadcastChannel(name);
        channel.onmessage = ({ data }) => on(data);
        return { window, channel };
    }""",
)
private external fun opened(address: String, name: String, on: (String) -> Unit): JsAny?

@JsFun("({ window, channel }) => { channel.postMessage('close'); channel.close(); window.close(); }")
private external fun close(open: JsAny)

/**
 * Where the browser holds the endpoint's pass itself, only which repositories it is for is kept beside the page. A page
 * on any other domain is handed the pass, and holds it for as long as it is open: the next time GitHub is asked again. What is kept is kept under [key].
 */
class SignedInBrowser(private val key: String) : SignedIn {
    private var held: String? = null

    override suspend fun kept(): String? = held ?: stored(key)

    override suspend fun keep(value: String?) {
        // Another tab may let go of repositories meanwhile, so what is stored is not held as well.
        val handed = value != null && Json.parseToJsonElement(value).jsonObject["pass"].let { it != null && it !is JsonNull }
        held = value.takeIf { handed }
        store(key, value.takeIf { !handed })
    }
}

@JsFun("(key) => localStorage.getItem(key)")
private external fun stored(key: String): String?

@JsFun("(key, value) => value === null || value === undefined ? localStorage.removeItem(key) : localStorage.setItem(key, value)")
private external fun store(key: String, value: String?)
