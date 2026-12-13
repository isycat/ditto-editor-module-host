package toolkit.shell

/**
 * The web, read: one GET of an `http` or `https` address, its redirects followed, through each system's own client (the
 * JVM's, WinHTTP on Windows, NSURLSession on macOS, libcurl on Linux). Blocks the calling thread; call it off the
 * interface's.
 */
expect object Web {
    /** What [url] answers with 200 OK, within [timeoutMillis]; null where it answered otherwise, or not at all. */
    fun get(url: String, timeoutMillis: Int = 20_000): ByteArray?
}
