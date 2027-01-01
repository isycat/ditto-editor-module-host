package com.isycat.ditto.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import toolkit.files.FilePath
import toolkit.shell.Web

/**
 * GitHub on a computer, signed in to through [signIn]: its pages open in the person's browser, as [browse] does, and the
 * system keeps who is signed in, in an entry [named] so (on Linux of [schema]). What is worked on is kept in `github`
 * under [kept]. A program that names them anew has signed everybody out and lost what was not committed.
 */
fun desktopGitHub(signIn: String, kept: FilePath, named: String, schema: String, browse: (address: String) -> Boolean): GitHub {
    val http = SystemHttp()
    return GitHub(http, Connection(http, signIn, SystemPages(browse), SystemCredentials(named, signIn, schema))) {
        FolderCopy(kept.resolve("github"), it)
    }
}

/** A computer's requests, each system's own way and through its own proxy settings. */
class SystemHttp : Http {
    override suspend fun send(method: String, url: String, headers: Map<String, String>, body: String?): Answer {
        val answer = withContext(Dispatchers.IO) { Web.send(method, url, headers, body?.encodeToByteArray(), LONGEST) }
        return answer?.let { Answer(it.status, it.body.decodeToString()) } ?: throw Unreachable()
    }

    private companion object {
        /** In ms. A file of 9 MB goes along as 12, and a slow line takes minutes for it. */
        const val LONGEST = 300_000
    }
}

/**
 * GitHub's pages in the person's browser, which [browse] opens, false where it can't. GitHub returns to an address on this
 * computer, open only for as long as it is waited on, which sends the browser on to the page that says to go back to the app.
 */
class SystemPages(private val browse: (address: String) -> Boolean) : GitHubPages {
    override suspend fun visit(signIn: SignIn, at: (back: String, page: String?) -> String): Returned {
        val callback = Callback(CALLBACK, signIn.connected)
        return try {
            // By number, as RFC 8252 asks: a name could be made to lead elsewhere.
            val back = "http://127.0.0.1:${callback.port}$CALLBACK"
            open(at(back, null))
            Returned(back, valuesOf(callback.returned()))
        } finally {
            callback.close()
        }
    }

    override fun open(address: String) {
        if (!browse(address)) throw NotConnected.Unavailable()
    }

    override fun done() = Unit

    private companion object {
        const val CALLBACK = "/callback"
    }
}

/** Waits on a port of this computer alone for a browser to ask for [path], and sends it on to the page at [then]. */
internal expect class Callback(path: String, then: String) {
    val port: Int

    /** What the browser asked [path] with, after its `?`. */
    suspend fun returned(): String

    fun close()
}

/** The names and values of an address's [query]. */
internal fun valuesOf(query: String): Map<String, String> =
    query.split('&').filter { '=' in it }.associate { it.substringBefore('=') to unescaped(it.substringAfter('=')) }

/** [text] of a query as it was before it was escaped. */
private fun unescaped(text: String): String {
    val bytes = ArrayList<Byte>()
    var at = 0
    while (at < text.length) {
        val byte = if (text[at] == '%') text.substring(at + 1, minOf(at + 3, text.length)).takeIf { it.length == 2 }?.toIntOrNull(16) else null
        when {
            byte != null -> {
                bytes += byte.toByte()
                at += 2
            }
            text[at] == '+' -> bytes += ' '.code.toByte()
            else -> text[at].toString().encodeToByteArray().forEach(bytes::add)
        }
        at++
    }
    return bytes.toByteArray().decodeToString()
}
