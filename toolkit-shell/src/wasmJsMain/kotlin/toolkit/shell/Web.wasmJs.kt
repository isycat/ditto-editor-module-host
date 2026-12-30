package toolkit.shell

/** A page reads the web through the browser, never blocking: [get] gives nothing. */
actual object Web {
    actual fun get(url: String, timeoutMillis: Int): ByteArray? = null
    actual fun part(url: String, from: Long, length: Int, timeoutMillis: Int): ByteArray? = null
    actual fun post(url: String, contentType: String, body: ByteArray, timeoutMillis: Int): WebResponse? = null
}
