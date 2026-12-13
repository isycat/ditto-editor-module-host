package toolkit.shell

/** A page reads the web through the browser, never blocking: [get] gives nothing. */
actual object Web {
    actual fun get(url: String, timeoutMillis: Int): ByteArray? = null
}
