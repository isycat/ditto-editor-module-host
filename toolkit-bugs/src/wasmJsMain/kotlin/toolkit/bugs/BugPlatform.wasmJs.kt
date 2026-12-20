package toolkit.bugs

private var registeredSource: BugSource? = null

internal actual fun bugFilingSource(): BugSource? = registeredSource

internal actual fun setBugFilingSource(source: BugSource?) {
    registeredSource = source
}

internal actual fun bugEnv(name: String): String? = null

internal actual fun bugSystemInfo(): String = "Browser (WebAssembly)"

internal actual fun openUrlInDefaultBrowser(url: String): Boolean = false

actual fun defaultBugFiler(): BugFiler? = null
