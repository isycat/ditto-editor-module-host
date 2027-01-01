package com.isycat.ditto.github

/** What a server answered: its [status] and [body]. */
class Answer(val status: Int, val body: String)

/** Requests over the web, each platform's own way: the browser's fetch, or the desktop's client. */
fun interface Http {
    /** Sends [body], where there is one, to [url]; fails with [Unreachable] where no answer came. */
    suspend fun send(method: String, url: String, headers: Map<String, String>, body: String?): Answer
}

/** No answer came: the network is away, or the server is. */
class Unreachable(cause: Throwable? = null) : Exception("no answer", cause)
