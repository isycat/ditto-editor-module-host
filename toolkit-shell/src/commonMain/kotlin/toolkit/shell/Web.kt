package toolkit.shell

/** An HTTP response: its status code and raw body bytes. */
class WebResponse(val status: Int, val body: ByteArray)

/**
 * The web, read and written: one GET or POST of an `http` or `https` address, its redirects followed, through each
 * system's own client (the JVM's, WinHTTP on Windows, NSURLSession on macOS, libcurl on Linux). Blocks the calling
 * thread; call it off the interface's.
 */
expect object Web {
    /** What [url] answers with 200 OK, within [timeoutMillis]; null where it answered otherwise, or not at all. */
    fun get(url: String, timeoutMillis: Int = 20_000): ByteArray?

    /** POSTs [body] with [contentType] to [url], within [timeoutMillis]; its status and body, or null where nothing answered. */
    fun post(url: String, contentType: String, body: ByteArray, timeoutMillis: Int = 20_000): WebResponse?
}
