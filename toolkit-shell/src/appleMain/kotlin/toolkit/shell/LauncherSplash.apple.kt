package toolkit.shell

/** No launcher of the toolkit's starts a program on macOS: its bundle does (toolkit.packaging.MacSplash). */
internal actual fun connectClaim(named: String): Long? = null

internal actual fun writeClaim(claim: Long, what: String) = Unit
