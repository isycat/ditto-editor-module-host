package toolkit.bugs

private var registeredSource: BugSource? = null

internal actual fun bugFilingSource(): BugSource? = registeredSource

internal actual fun setBugFilingSource(source: BugSource?) {
    registeredSource = source
}

internal actual fun bugEnv(name: String): String? = null

internal actual fun bugSystemInfo(): String = "Browser (WebAssembly)"

/**
 * Opens [url] in a new tab, which can't reach this page; false where the browser blocked it, as it may where no press
 * led here. The tab opens empty and lets go of its opener before it goes to [url]: asked for with `noopener`, a tab
 * that opened would answer as one that was blocked.
 */
internal actual fun openUrlInDefaultBrowser(url: String): Boolean = openTab(url)

private fun openTab(url: String): Boolean = js(
    """{
        const tab = window.open('', '_blank');
        if (!tab) return false;
        tab.opener = null;
        tab.location.replace(url);
        return true;
    }""",
)

actual fun defaultBugFiler(): BugFiler? = null
