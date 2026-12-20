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

actual fun defaultBugFiler(): BugFiler? = BugReports().filer
