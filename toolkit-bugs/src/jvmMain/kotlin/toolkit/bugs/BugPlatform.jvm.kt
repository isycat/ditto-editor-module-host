package toolkit.bugs

import toolkit.shell.Outside

@Volatile
private var registeredSource: BugSource? = null

internal actual fun bugFilingSource(): BugSource? = registeredSource

internal actual fun setBugFilingSource(source: BugSource?) {
    registeredSource = source
}

internal actual fun bugEnv(name: String): String? = System.getenv(name)

internal actual fun bugSystemInfo(): String =
    "${System.getProperty("os.name")} ${System.getProperty("os.version")} ${System.getProperty("os.arch")}, Java ${System.getProperty("java.version")}"

internal actual fun openUrlInDefaultBrowser(url: String): Boolean = Outside.browse(url)

internal actual fun openTabAhead(): AheadTab? = null

internal actual val laterPost: (suspend (url: String, contentType: String, body: ByteArray) -> toolkit.shell.WebResponse?)? = null

internal actual suspend fun learnSystem() {}

actual fun defaultBugFiler(): BugFiler? = BugReports().filer
