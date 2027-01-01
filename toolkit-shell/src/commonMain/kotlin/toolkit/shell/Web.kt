package toolkit.shell

/** An HTTP response: its status code and raw body bytes. */
class WebResponse(val status: Int, val body: ByteArray)

/**
 * The web, read and written: one request of an `http` or `https` address, its redirects followed, through each
 * system's own client (the JVM's, WinHTTP on Windows, NSURLSession on macOS, libcurl on Linux). Blocks the calling
 * thread; call it off the interface's.
 */
expect object Web {
    /** What [url] answers with 200 OK, within [timeoutMillis]; null where it answered otherwise, or not at all. */
    fun get(url: String, timeoutMillis: Int = 20_000): ByteArray?

    /**
     * Up to [length] bytes of what [url] holds from byte [from], as a large download is read piece by piece; fewer where it
     * ends first. Null where it was not answered with that part alone (206), or not at all.
     */
    fun part(url: String, from: Long, length: Int, timeoutMillis: Int = 60_000): ByteArray?

    /** POSTs [body] with [contentType] to [url], within [timeoutMillis]; its status and body, or null where nothing answered. */
    fun post(url: String, contentType: String, body: ByteArray, timeoutMillis: Int = 20_000): WebResponse?

    /**
     * Sends [method] (`PATCH`, `DELETE`) to [url] with [headers] and, where there is one, [body], within [timeoutMillis]; its
     * status and body whatever the status, or null where nothing answered. No cookie is sent or kept, and nothing is
     * answered from a cache.
     */
    fun send(method: String, url: String, headers: Map<String, String> = emptyMap(), body: ByteArray? = null, timeoutMillis: Int = 20_000): WebResponse?
}
